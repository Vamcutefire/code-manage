package org.example.smartcustomer.service.analysis.entrypoint;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.entity.IntentDict;
import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.KnowledgeManagementService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 意图词典入口匹配服务。
 *
 * 负责：
 * - 根据用户问题匹配 intent_dict。
 * - 将意图词典中的 entryPoints 转换为前端可展示的入口候选。
 *
 * 不负责：
 * - 执行语义向量检索、图谱 endpoint 搜索或调用链追溯。
 * - 判断用户问题最终任务类型。
 *
 * 输入：
 * - 用户问题和已命中的 methodLabel 集合。
 *
 * 输出：
 * - 来自意图词典的 EntryPoint 候选。
 */
@Slf4j
@Service
public class IntentEntryPointMatcher {

    private final KnowledgeManagementService kmService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public IntentEntryPointMatcher(KnowledgeManagementService kmService) {
        this.kmService = kmService;
    }

    public List<InteractiveAnalysisService.EntryPoint> match(String question, Set<String> seenIds) {
        List<InteractiveAnalysisService.EntryPoint> entryPoints = new ArrayList<>();
        // intent_dict 是人工/导入维护的高置信入口来源，优先级高于语义检索和图谱关键词搜索。
        List<IntentDict> matchedIntents = kmService.matchIntents("ats-avd", question);
        log.info("意图匹配: 命中 {} 个意图", matchedIntents.size());
        for (IntentDict intent : matchedIntents) {
            String entryPointsJson = intent.getEntryPoints();
            if (entryPointsJson == null || entryPointsJson.isEmpty()) {
                continue;
            }
            try {
                // entryPoints 存储为 JSON 数组，字段通常包含 methodLabel 和可选 endpoint。
                JsonNode eps = objectMapper.readTree(entryPointsJson);
                for (JsonNode ep : eps) {
                    String methodLabel = ep.path("methodLabel").asText("");
                    String endpoint = ep.path("endpoint").asText(null);
                    // seenIds 贯穿多个数据源，避免同一个方法被重复展示。
                    if (!methodLabel.isEmpty() && !seenIds.contains(methodLabel)) {
                        seenIds.add(methodLabel);
                        InteractiveAnalysisService.EntryPoint entry = new InteractiveAnalysisService.EntryPoint();
                        entry.setMethodLabel(methodLabel);
                        // 有 endpoint 的候选可以直接作为 HTTP 接口展示；没有 endpoint 的保留为方法候选。
                        entry.setEntryPointType(endpoint != null ? "HTTP接口" : "方法");
                        entry.setEndpoint(endpoint);
                        entry.setSource("意图词典:" + intent.getIntent());
                        entryPoints.add(entry);
                    }
                }
            } catch (Exception e) {
                log.warn("解析 entryPoints 失败: {}", e.getMessage());
            }
        }
        return entryPoints;
    }
}
