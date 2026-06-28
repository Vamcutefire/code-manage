package org.example.smartcustomer.service.analysis.entrypoint;

import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.KnowledgeGraphQueryService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 图谱节点清单服务。
 *
 * 负责：
 * - 按节点类型读取配置、表、外部调用等清单。
 *
 * 不负责：
 * - endpoint 清单、业务域过滤或意图识别。
 */
@Service
public class GraphNodeInventoryService {

    private final KnowledgeGraphQueryService kgQueryService;

    public GraphNodeInventoryService(KnowledgeGraphQueryService kgQueryService) {
        this.kgQueryService = kgQueryService;
    }

    public List<InteractiveAnalysisService.EntryPoint> listNodes(String graphType, String displayType) {
        List<InteractiveAnalysisService.EntryPoint> entries = new ArrayList<>();
        // 空关键词代表按节点类型盘点全部事实，例如 ConfigKey、Table、ExternalCall。
        for (Map<String, Object> row : kgQueryService.searchNodes("", graphType, 200)) {
            String label = asString(row.get("label"));
            if (label == null) {
                continue;
            }
            InteractiveAnalysisService.EntryPoint entry = new InteractiveAnalysisService.EntryPoint();
            // 暂复用 EntryPoint 作为前端展示模型；methodLabel 在这里承载图谱节点 label。
            entry.setMethodLabel(label);
            entry.setEntryPointType(displayType);
            entry.setTitle(label);
            entry.setSource("全部" + graphType);
            entries.add(entry);
        }
        return entries;
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
