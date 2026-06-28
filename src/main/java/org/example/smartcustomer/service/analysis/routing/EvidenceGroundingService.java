package org.example.smartcustomer.service.analysis.routing;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.entity.BusinessGlossary;
import org.example.smartcustomer.entity.IntentDict;
import org.example.smartcustomer.service.KnowledgeGraphQueryService;
import org.example.smartcustomer.service.KnowledgeManagementService;
import org.example.smartcustomer.service.analysis.QuestionUnderstandingResult;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 问题理解事实校验服务。
 *
 * 负责把 LLM 抽取出的业务词/实体线索落到现有知识库证据上。
 * LLM 不可用时，也由这里生成可解释候选，而不是直接走旧规则兜底。
 */
@Slf4j
@Service
public class EvidenceGroundingService {
    private static final String SYSTEM_CODE = "ats-avd";
    private static final Pattern METHOD_HINT = Pattern.compile("\\b[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+\\b");

    private final KnowledgeGraphQueryService kgQueryService;
    private final KnowledgeManagementService kmService;
    private volatile List<BusinessGlossary> glossaryCache;

    public EvidenceGroundingService(KnowledgeGraphQueryService kgQueryService,
                                    KnowledgeManagementService kmService) {
        this.kgQueryService = kgQueryService;
        this.kmService = kmService;
    }

    /** 延迟加载 glossary 缓存（线程安全） */
    private List<BusinessGlossary> getGlossary() {
        if (glossaryCache == null) {
            synchronized (this) {
                if (glossaryCache == null) {
                    try {
                        glossaryCache = kmService.listGlossary(SYSTEM_CODE);
                        log.info("加载 glossary 缓存: {} 条", glossaryCache.size());
                    } catch (Exception e) {
                        log.warn("加载 glossary 失败: {}", e.getMessage());
                        glossaryCache = List.of();
                    }
                }
            }
        }
        return glossaryCache;
    }

    /** 刷新 glossary 缓存（导入数据后调用） */
    public void refreshGlossaryCache() {
        glossaryCache = null;
    }

    public GroundedEvidence ground(String question, QuestionUnderstandingResult understanding) {
        String text = question == null ? "" : question.trim();
        GroundedEvidence evidence = new GroundedEvidence();
        evidence.getBusinessTerms().addAll(understanding.getBusinessTerms());
        evidence.getEntityHints().addAll(understanding.getEntityHints());

        addTextEvidence(text, evidence);
        addIntentEvidence(text, evidence);
        addMethodEvidence(evidence);
        addEndpointTargetEvidence(text, understanding, evidence);
        return evidence;
    }

    private void addTextEvidence(String question, GroundedEvidence evidence) {
        // 从 glossary 表动态匹配业务词，不硬编码任何业务词
        for (BusinessGlossary term : getGlossary()) {
            if (term.getTerm() != null && question.contains(term.getTerm())) {
                addUnique(evidence.getBusinessTerms(), term.getTerm());
            }
            // 检查别名
            if (term.getAliases() != null && !term.getAliases().isBlank()) {
                for (String alias : term.getAliases().split(",")) {
                    String trimmed = alias.trim();
                    if (!trimmed.isEmpty() && question.contains(trimmed)) {
                        addUnique(evidence.getBusinessTerms(), trimmed);
                    }
                }
            }
        }
        // 抽取 Java 风格实体短名（如 AvApi.query、com.tuniu.avd.web.api.AvApi）
        Matcher matcher = METHOD_HINT.matcher(question);
        while (matcher.find()) {
            String hint = matcher.group();
            if (!"api".equalsIgnoreCase(hint)) {
                addUnique(evidence.getEntityHints(), hint);
            }
        }
    }

    private void addIntentEvidence(String question, GroundedEvidence evidence) {
        try {
            List<IntentDict> intents = kmService.matchIntents(SYSTEM_CODE, question);
            log.info("证据落地-意图匹配 | 命中 {} 个意图 | 问题: {}", intents.size(), question);
            for (IntentDict intent : intents) {
                addUnique(evidence.getBusinessTerms(), intent.getIntent());
                addTokens(evidence.getBusinessTerms(), intent.getKeywords());
                addTokens(evidence.getBusinessTerms(), intent.getSynonyms());
                evidence.getReasons().add("命中业务意图词典：" + intent.getIntent());
            }
        } catch (Exception e) {
            log.debug("业务意图证据查询失败: {}", e.getMessage());
        }
    }

    private void addMethodEvidence(GroundedEvidence evidence) {
        for (String hint : new ArrayList<>(evidence.getEntityHints())) {
            try {
                List<Map<String, Object>> nodes = kgQueryService.searchNodes(hint, "Method", 5);
                for (Map<String, Object> node : nodes) {
                    Object label = node.get("label");
                    if (label != null) {
                        addUnique(evidence.getMethodLabels(), String.valueOf(label));
                    }
                }
                if (!nodes.isEmpty()) {
                    evidence.getReasons().add("图谱命中方法实体：" + hint);
                }
            } catch (Exception e) {
                log.debug("方法实体证据查询失败: {}", e.getMessage());
            }
        }
    }

    private void addEndpointTargetEvidence(String text, QuestionUnderstandingResult understanding, GroundedEvidence evidence) {
        String lower = text.toLowerCase(Locale.ROOT);
        boolean asksEndpoint = "endpoint".equals(understanding.getTargetType())
            || text.contains("接口") || text.contains("端点") || lower.contains("api") || lower.contains("endpoint");
        if (asksEndpoint) {
            evidence.setEndpointTarget(true);
        }
    }

    private void addTokens(List<String> values, String csv) {
        if (csv == null || csv.isBlank()) {
            return;
        }
        for (String token : csv.split("[,，]")) {
            addUnique(values, token);
        }
    }

    private void addUnique(List<String> values, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        String clean = value.trim();
        if (!values.contains(clean)) {
            values.add(clean);
        }
    }

    @Data
    public static class GroundedEvidence {
        private List<String> businessTerms = new ArrayList<>();
        private List<String> entityHints = new ArrayList<>();
        private List<String> methodLabels = new ArrayList<>();
        private List<String> endpointLabels = new ArrayList<>();
        private List<String> reasons = new ArrayList<>();
        private boolean endpointTarget;
    }
}
