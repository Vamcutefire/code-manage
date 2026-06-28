package org.example.smartcustomer.service.analysis.entrypoint;

import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 业务域 Endpoint 清单服务。
 *
 * 负责：
 * - 对业务域问题执行多关键词 Endpoint 查询。
 * - 图谱关键词未命中时，回退到 intent_dict.entryPoints 这类人工/导入证据。
 *
 * 不负责：
 * - 判断用户问题是否属于业务域盘点。
 * - 执行深度代码分析或 LLM 总结。
 */
@Service
public class BusinessDomainEndpointInventoryService {

    private final EndpointInventoryService endpointInventoryService;
    private final EntryPointCandidateService entryPointCandidateService;

    public BusinessDomainEndpointInventoryService(EndpointInventoryService endpointInventoryService,
                                                  EntryPointCandidateService entryPointCandidateService) {
        this.endpointInventoryService = endpointInventoryService;
        this.entryPointCandidateService = entryPointCandidateService;
    }

    public List<InteractiveAnalysisService.EntryPoint> listBusinessDomainEndpoints(String question,
                                                                                    List<String> businessTerms,
                                                                                    List<String> targetHints) {
        List<InteractiveAnalysisService.EntryPoint> entries = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        // 第一优先：意图词典匹配（最精准，直接拿到业务词→入口映射）
        addAll(entries, seen, entryPointCandidateService.matchIntentEntryPoints(question, seen));

        // 第二优先：用业务词（仅中文或长英文词）查 Neo4j Endpoint description/javadoc
        // 过滤掉泛化编程词（com/tuniu/query/request 等），避免噪声命中
        for (String keyword : businessTerms) {
            if (!isSearchableBusinessTerm(keyword)) continue;
            addAll(entries, seen, endpointInventoryService.listEndpointsByKeyword(keyword));
            // 如果已经通过业务词命中了足够多的结果，不再继续用更多关键词搜索
            if (entries.size() >= 50) break;
        }

        // 第三优先：用业务词逐个查意图词典（覆盖问题文本不完全匹配的情况）
        if (entries.isEmpty()) {
            for (String keyword : businessTerms) {
                if (!isSearchableBusinessTerm(keyword)) continue;
                addAll(entries, seen, entryPointCandidateService.matchIntentEntryPoints(keyword, seen));
                if (!entries.isEmpty()) break;
            }
        }

        return entries;
    }

    /** 判断一个词是否适合用于 Neo4j 关键词检索（过滤泛化编程词） */
    private boolean isSearchableBusinessTerm(String keyword) {
        if (keyword == null || keyword.length() < 2) return false;
        String lower = keyword.toLowerCase();
        // 过滤常见编程包名/类名片段
        Set<String> genericTokens = Set.of(
            "com", "tuniu", "avd", "web", "api", "intf", "dto", "req", "request",
            "response", "object", "string", "list", "map", "get", "set", "query",
            "find", "check", "update", "create", "delete", "select",
            "save", "add", "remove", "send", "publish", "and", "the", "for",
            "real", "time", "result", "method", "class", "type", "value"
        );
        if (genericTokens.contains(lower)) return false;
        // 纯数字或太短的不搜
        if (lower.matches("\\d+")) return false;
        // 包含中文的一定搜
        if (keyword.matches(".*[\\u4e00-\\u9fa5].*")) return true;
        // 英文词至少 4 个字符才搜
        return lower.length() >= 4;
    }

    private List<String> keywords(List<String> businessTerms, List<String> targetHints) {
        Set<String> values = new LinkedHashSet<>();
        addAll(values, businessTerms);
        addAll(values, targetHints);
        List<String> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.comparingInt(String::length).reversed());
        return sorted;
    }

    private void addAll(Set<String> values, List<String> source) {
        if (source == null) {
            return;
        }
        for (String value : source) {
            if (value != null && !value.isBlank()) {
                values.add(value.trim());
            }
        }
    }

    private void addAll(List<InteractiveAnalysisService.EntryPoint> target,
                        Set<String> seen,
                        List<InteractiveAnalysisService.EntryPoint> source) {
        for (InteractiveAnalysisService.EntryPoint entry : source == null ? List.<InteractiveAnalysisService.EntryPoint>of() : source) {
            if (entry == null) continue;
            String key = key(entry);
            if (key != null && seen.add(key)) {
                target.add(entry);
            }
        }
    }

    private String key(InteractiveAnalysisService.EntryPoint entry) {
        if (entry == null) return null;
        String method = entry.getMethodLabel() == null ? "" : entry.getMethodLabel();
        String endpoint = entry.getEndpoint() == null ? "" : entry.getEndpoint();
        // endpoint 为 null 的内部入口只按 methodLabel 去重
        String key = endpoint.isEmpty() ? "method|" + method : endpoint + "|" + method;
        return key.isBlank() ? null : key;
    }
}
