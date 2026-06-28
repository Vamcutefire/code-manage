package org.example.smartcustomer.service.analysis.understanding;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.entity.BusinessGlossary;
import org.example.smartcustomer.service.KnowledgeManagementService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class QuestionNormalizerService {

    private final KnowledgeManagementService kmService;
    private volatile List<BusinessGlossary> glossaryCache;

    @Autowired
    public QuestionNormalizerService(KnowledgeManagementService kmService) {
        this.kmService = kmService;
    }

    /** 延迟加载 glossary 缓存 */
    private List<BusinessGlossary> getGlossary() {
        if (glossaryCache == null) {
            synchronized (this) {
                if (glossaryCache == null) {
                    try {
                        glossaryCache = kmService.listGlossary("ats-avd");
                    } catch (Exception e) {
                        log.warn("加载 glossary 失败: {}", e.getMessage());
                        glossaryCache = List.of();
                    }
                }
            }
        }
        return glossaryCache;
    }

    public NormalizedQuestion normalize(String question) {
        String raw = question == null ? "" : question.trim();
        NormalizedQuestion result = new NormalizedQuestion();
        result.setRawQuestion(raw);

        String normalized = raw
            .replaceAll("[，。！？、；：,.!?;:]+", " ")
            .replaceAll("\\s+", " ")
            .trim();
        normalized = normalizeSynonyms(normalized);
        result.setNormalizedQuestion(normalized);
        result.setBusinessTerms(extractBusinessTerms(normalized));
        result.setActionTerms(extractActionTerms(normalized));
        result.setTargetTerms(extractTargetTerms(normalized));
        return result;
    }

    private String normalizeSynonyms(String text) {
        String value = text;
        value = value.replace("端点", "接口");
        value = value.replace("API", "接口");
        value = value.replace("api", "接口");
        value = value.replace("endpoint", "接口");
        value = value.replace("找一下", "查找");
        value = value.replace("帮我找", "查找");
        value = value.replace("列一下", "列出");
        value = value.replace("没数据", "无数据");
        value = value.replace("没有数据", "无数据");
        return value.replaceAll("\\s+", " ").trim();
    }

    /** 从 glossary 表动态匹配业务词，不硬编码任何业务词 */
    private List<String> extractBusinessTerms(String text) {
        List<String> terms = new ArrayList<>();
        for (BusinessGlossary term : getGlossary()) {
            if (term.getTerm() != null && text.contains(term.getTerm()) && !terms.contains(term.getTerm())) {
                terms.add(term.getTerm());
            }
            if (term.getAliases() != null && !term.getAliases().isBlank()) {
                for (String alias : term.getAliases().split(",")) {
                    String trimmed = alias.trim();
                    if (!trimmed.isEmpty() && text.contains(trimmed) && !terms.contains(trimmed)) {
                        terms.add(trimmed);
                    }
                }
            }
        }
        return terms;
    }

    private List<String> extractActionTerms(String text) {
        List<String> terms = new ArrayList<>();
        addIfContains(terms, text, "查找");
        addIfContains(terms, text, "查询");
        addIfContains(terms, text, "列出");
        addIfContains(terms, text, "盘点");
        addIfContains(terms, text, "分析");
        addIfContains(terms, text, "为什么");
        addIfContains(terms, text, "原因");
        addIfContains(terms, text, "调用链");
        return terms;
    }

    private List<String> extractTargetTerms(String text) {
        List<String> terms = new ArrayList<>();
        String lower = text.toLowerCase(Locale.ROOT);
        if (text.contains("接口") || lower.contains("url")) {
            terms.add("接口");
        }
        addIfContains(terms, text, "方法");
        addIfContains(terms, text, "类");
        addIfContains(terms, text, "配置");
        addIfContains(terms, text, "表");
        addIfContains(terms, text, "外部调用");
        return terms;
    }

    private void addIfContains(List<String> values, String text, String token) {
        if (text.contains(token) && !values.contains(token)) {
            values.add(token);
        }
    }

    @Data
    public static class NormalizedQuestion {
        private String rawQuestion;
        private String normalizedQuestion;
        private List<String> businessTerms = new ArrayList<>();
        private List<String> actionTerms = new ArrayList<>();
        private List<String> targetTerms = new ArrayList<>();
    }
}
