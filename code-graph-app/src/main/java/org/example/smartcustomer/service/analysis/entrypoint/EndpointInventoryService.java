package org.example.smartcustomer.service.analysis.entrypoint;

import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.KnowledgeGraphQueryService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Endpoint 清单服务。
 *
 * 负责：
 * - 从知识图谱读取 HTTP Endpoint 清单。
 * - 保留 endpoint + handler 粒度，不按 handler 合并。
 *
 * 不负责：
 * - 判断用户问题是否应该查全量或业务域 endpoint。
 * - 匹配意图词典、语义向量或调用 LLM。
 *
 * 输入：
 * - 当前阶段只接收固定全量查询。
 *
 * 输出：
 * - 前端可展示的 EntryPoint 列表。
 */
@Service
public class EndpointInventoryService {

    private final KnowledgeGraphQueryService kgQueryService;

    public EndpointInventoryService(KnowledgeGraphQueryService kgQueryService) {
        this.kgQueryService = kgQueryService;
    }

    public List<InteractiveAnalysisService.EntryPoint> listAllEndpoints() {
        return listEndpointsByKeyword("");
    }

    public List<InteractiveAnalysisService.EntryPoint> listEndpointsByKeyword(String keyword) {
        List<InteractiveAnalysisService.EntryPoint> entries = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        // 空关键词表示全量 endpoint 清单；业务词关键词表示限定在该业务域附近的 endpoint。
        for (Map<String, Object> row : kgQueryService.findEndpoints(keyword == null ? "" : keyword, 200)) {
            String endpoint = asString(row.get("endpoint"));
            String handler = asString(row.get("handler"));
            if (endpoint == null || handler == null) {
                continue;
            }
            // 同一个 handler 可能暴露多个 URL，所以按 endpoint + handler 去重，不能只按 handler 去重。
            String key = endpoint + "|" + handler;
            if (!seen.add(key)) {
                continue;
            }
            InteractiveAnalysisService.EntryPoint entry = new InteractiveAnalysisService.EntryPoint();
            entry.setMethodLabel(handler);
            entry.setEntryPointType("HTTP接口");
            entry.setEndpoint(endpoint);
            entry.setSource("全部Endpoint");
            entries.add(entry);
        }
        return entries;
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
