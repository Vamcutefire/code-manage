package org.example.smartcustomer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.entity.BusinessGlossary;
import org.example.smartcustomer.entity.IntentDict;
import org.example.smartcustomer.entity.SystemRegistry;
import org.example.smartcustomer.repository.BusinessGlossaryRepository;
import org.example.smartcustomer.repository.IntentDictRepository;
import org.example.smartcustomer.repository.SystemRegistryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 知识管理服务。
 * 提供意图词典和业务词汇的 CRUD + 文件导入/导出能力。
 * 对话页面通过此服务在线修改 glossary 和 manual intent，实时生效。
 */
@Slf4j
@Service
public class KnowledgeManagementService {

    private static final Set<String> GENERIC_INTENT_TOKENS = Set.of(
        "查询", "接口", "查询接口", "方法", "获取", "返回", "数据", "信息",
        "get", "set", "query", "select", "update", "delete", "read", "write"
    );

    private final IntentDictRepository intentRepo;
    private final BusinessGlossaryRepository glossaryRepo;
    private final SystemRegistryRepository systemRepo;
    private final ObjectMapper mapper = new ObjectMapper();

    public KnowledgeManagementService(IntentDictRepository intentRepo,
                                       BusinessGlossaryRepository glossaryRepo,
                                       SystemRegistryRepository systemRepo) {
        this.intentRepo = intentRepo;
        this.glossaryRepo = glossaryRepo;
        this.systemRepo = systemRepo;
    }

    // ============ 系统管理 ============

    public List<SystemRegistry> listSystems() {
        return systemRepo.findAll();
    }

    // ============ 业务词汇 ============

    public List<BusinessGlossary> listGlossary(String systemCode) {
        return glossaryRepo.findBySystemCode(systemCode);
    }

    @Transactional
    public BusinessGlossary saveGlossary(GlossaryInput input) {
        String systemCode = input.getSystemCode() != null ? input.getSystemCode() : "ats-avd";
        BusinessGlossary g = glossaryRepo.findBySystemCodeAndTerm(systemCode, input.getTerm())
            .orElse(new BusinessGlossary());
        g.setSystemCode(systemCode);
        g.setTerm(input.getTerm());
        g.setMeaning(input.getMeaning());
        g.setAliases(input.getAliases() != null ? String.join(",", input.getAliases()) : "");
        g.setConfidence(input.getConfidence() != null ? input.getConfidence() : new BigDecimal("0.50"));
        g.setSource("manual");
        g.setStatus(input.getStatus() != null ? input.getStatus() : "confirmed");
        return glossaryRepo.save(g);
    }

    @Transactional
    public void deleteGlossary(String systemCode, String term) {
        glossaryRepo.findBySystemCodeAndTerm(systemCode, term)
            .ifPresent(glossaryRepo::delete);
    }

    /** 导出 glossary 为 JSON 文件格式（供 build-semantic-documents 使用） */
    public Map<String, Object> exportGlossary(String systemCode) {
        List<BusinessGlossary> all = glossaryRepo.findBySystemCode(systemCode);
        List<Map<String, Object>> terms = all.stream().map(g -> {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("term", g.getTerm());
            t.put("meaning", g.getMeaning());
            t.put("aliases", g.getAliases() != null ? Arrays.asList(g.getAliases().split(",")) : new ArrayList<>());
            t.put("confidence", g.getConfidence() != null ? g.getConfidence().doubleValue() : 0.5);
            t.put("source", g.getSource());
            t.put("status", g.getStatus());
            return t;
        }).collect(Collectors.toList());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "0.1.0");
        result.put("terms", terms);
        return result;
    }

    // ============ 意图词典 ============

    public List<IntentDict> listIntents(String systemCode) {
        return intentRepo.findBySystemCode(systemCode);
    }

    public List<IntentDict> listManualIntents(String systemCode) {
        return intentRepo.findBySystemCode(systemCode).stream()
            .filter(i -> "manual".equals(i.getSource()))
            .collect(Collectors.toList());
    }

    @Transactional
    public IntentDict saveIntent(IntentInput input) {
        String systemCode = input.getSystemCode() != null ? input.getSystemCode() : "ats-avd";
        IntentDict intent = intentRepo.findBySystemCodeAndIntentAndScope(systemCode, input.getIntent(), input.getScope())
            .orElse(new IntentDict());
        intent.setSystemCode(systemCode);
        intent.setIntent(input.getIntent());
        intent.setIntentType(input.getIntentType() != null ? input.getIntentType() : "UNKNOWN");
        intent.setScope(input.getScope() != null ? input.getScope() : "endpoint");
        intent.setSynonyms(input.getSynonyms() != null ? String.join(",", input.getSynonyms()) : "");
        intent.setKeywords(input.getKeywords() != null ? String.join(",", input.getKeywords()) : "");
        try {
            intent.setEntryPoints(mapper.writeValueAsString(input.getEntryPoints() != null ? input.getEntryPoints() : new ArrayList<>()));
        } catch (Exception e) {
            intent.setEntryPoints("[]");
        }
        intent.setRelatedTables(input.getRelatedTables() != null ? String.join(",", input.getRelatedTables()) : "");
        intent.setRelatedConfigs(input.getRelatedConfigs() != null ? String.join(",", input.getRelatedConfigs()) : "");
        intent.setIntentTags(input.getIntentTags() != null ? String.join(",", input.getIntentTags()) : "");
        intent.setRiskSignals(input.getRiskSignals() != null ? String.join(",", input.getRiskSignals()) : "");
        intent.setSource("manual");
        intent.setReviewStatus("reviewed");
        return intentRepo.save(intent);
    }

    @Transactional
    public void deleteIntent(String systemCode, String intent, String scope) {
        intentRepo.findBySystemCodeAndIntentAndScope(systemCode, intent, scope)
            .ifPresent(intentRepo::delete);
    }

    /** 从 intent_dict.json 文件导入 */
    @Transactional
    public int importIntentDict(String systemCode, boolean rebuild) {
        // 这里从文件读取的逻辑由 Controller 调用时传入
        return 0;
    }

    // ============ 查询用：意图匹配 ============

    /** 关键词匹配意图 */
    public List<IntentDict> matchIntents(String systemCode, String query) {
        List<IntentDict> all = intentRepo.findBySystemCode(systemCode);
        String queryLower = query.toLowerCase();
        return all.stream()
            .filter(i -> {
                String synonyms = i.getSynonyms() != null ? i.getSynonyms().toLowerCase() : "";
                String keywords = i.getKeywords() != null ? i.getKeywords().toLowerCase() : "";
                String intent = i.getIntent() != null ? i.getIntent().toLowerCase() : "";
                // intent 字段也按逗号拆分后匹配（如 "余位查询,实时接口" → "余位查询" + "实时接口"）
                return splitTokens(intent).stream().anyMatch(token -> matchesIntentToken(queryLower, token))
                    || splitTokens(synonyms).stream().anyMatch(token -> matchesIntentToken(queryLower, token))
                    || splitTokens(keywords).stream().anyMatch(token -> matchesIntentToken(queryLower, token));
            })
            .sorted((a, b) -> {
                // manual 优先
                int sa = "manual".equals(a.getSource()) ? 0 : 1;
                int sb = "manual".equals(b.getSource()) ? 0 : 1;
                return sa - sb;
            })
            .collect(Collectors.toList());
    }

    private boolean matchesIntentToken(String queryLower, String token) {
        if (token == null) return false;
        String clean = token.trim().toLowerCase();
        if (clean.isEmpty() || GENERIC_INTENT_TOKENS.contains(clean)) return false;
        // 精确子串匹配
        if (queryLower.contains(clean)) return true;
        // 反向子串匹配（token 包含 query，适用于 query 是 token 的一部分）
        if (queryLower.length() >= 2
            && clean.length() >= 2
            && !GENERIC_INTENT_TOKENS.contains(queryLower)
            && clean.contains(queryLower)) return true;
        // 中文 2-gram 匹配：仅当 token 含中文且至少 4 字时才做 2-gram
        // 这样 "余位查询"（4字）能匹配 "查询余位"（共享 "查询"/"余位" 2-gram）
        // 但 "查询"（2字通用词）不会触发 2-gram 导致大量误匹配
        if (clean.length() >= 4 && queryLower.length() >= 4 && hasChinese(clean)) {
            for (String bigram : chineseBigrams(clean)) {
                // 只用包含特定业务字的 2-gram，排除纯通用词 2-gram
                if (bigram.length() == 2 && queryLower.contains(bigram)
                    && !isGenericBigram(bigram)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasChinese(String text) {
        return text.matches(".*[\\u4e00-\\u9fa5].*");
    }

    /** 判断 2-gram 是否是通用词组合（无业务区分度） */
    private boolean isGenericBigram(String bigram) {
        Set<String> genericBigrams = Set.of(
            "查询", "接口", "方法", "这个", "如果", "返回", "参数",
            "处理", "判断", "检查", "获取", "设置", "保存", "删除",
            "修改", "添加", "加载", "执行", "操作", "说明", "描述"
        );
        return genericBigrams.contains(bigram);
    }

    /** 提取中文 2-gram（连续两个中文字符） */
    private List<String> chineseBigrams(String text) {
        List<String> bigrams = new ArrayList<>();
        // 提取所有连续中文字符段
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[\\u4e00-\\u9fa5]+").matcher(text);
        while (m.find()) {
            String segment = m.group();
            if (segment.length() >= 2) {
                for (int i = 0; i < segment.length() - 1; i++) {
                    bigrams.add(segment.substring(i, i + 2));
                }
            }
        }
        return bigrams;
    }

    private List<String> splitTokens(String value) {
        if (value == null || value.isBlank()) return Collections.emptyList();
        return Arrays.stream(value.split("[,，]"))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toList());
    }

    // ============ DTO ============

    @Data
    public static class GlossaryInput {
        private String systemCode;
        private String term;
        private String meaning;
        private List<String> aliases;
        private BigDecimal confidence;
        private String status;
    }

    @Data
    public static class IntentInput {
        private String systemCode;
        private String intent;
        private String intentType;
        private String scope;
        private List<String> synonyms;
        private List<String> keywords;
        private List<Map<String, Object>> entryPoints;
        private List<String> relatedTables;
        private List<String> relatedConfigs;
        private List<String> intentTags;
        private List<String> riskSignals;
    }
}
