package org.example.smartcustomer.api;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.service.KnowledgeGraphIngestService;
import org.example.smartcustomer.service.KnowledgeGraphQueryService;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识图谱管理 + 查询接口。
 *
 *  - POST /api/kg/ingest              全量导入 knowledge_graph.json
 *  - GET  /api/kg/stats               图谱统计
 *  - POST /api/kg/callers             查询谁调用了某方法
 *  - POST /api/kg/callees             查询某方法调用了谁
 *  - POST /api/kg/call-chain          查询调用链（多跳）
 *  - POST /api/kg/endpoints           查询 API 端点
 *  - POST /api/kg/table-usage         查询表的使用方
 *  - POST /api/kg/config-usage        查询配置项的使用方
 *  - POST /api/kg/class-methods       查询类的方法列表
 *  - POST /api/kg/search              通用节点搜索
 */
@Slf4j
@RestController
@RequestMapping("/api/kg")
public class KnowledgeGraphController {

    private final KnowledgeGraphIngestService ingestService;
    private final KnowledgeGraphQueryService queryService;

    public KnowledgeGraphController(KnowledgeGraphIngestService ingestService,
                                      KnowledgeGraphQueryService queryService) {
        this.ingestService = ingestService;
        this.queryService = queryService;
    }

    @Data
    public static class IngestRequest {
        private boolean rebuild = true;
    }

    @Data
    public static class LabelRequest {
        private String label;
        private int limit = 20;
    }

    @Data
    public static class CallChainRequest {
        private String label;
        private int depth = 3;
        private int limit = 20;
    }

    @Data
    public static class KeywordRequest {
        private String keyword;
        private int limit = 20;
    }

    @Data
    public static class SearchRequest {
        private String keyword;
        private String type;
        private int limit = 20;
    }

    @PostMapping("/ingest")
    public Map<String, Object> ingest(@RequestBody(required = false) IngestRequest req) {
        boolean rebuild = req == null || req.isRebuild();
        log.info("触发知识图谱导入, rebuild={}", rebuild);
        int count = ingestService.ingestAll(rebuild);
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("nodeCount", count);
        return resp;
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return queryService.getStats();
    }

    @PostMapping("/callers")
    public List<Map<String, Object>> callers(@RequestBody LabelRequest req) {
        return queryService.findCallers(req.getLabel(), req.getLimit());
    }

    @PostMapping("/callees")
    public List<Map<String, Object>> callees(@RequestBody LabelRequest req) {
        return queryService.findCallees(req.getLabel(), req.getLimit());
    }

    @PostMapping("/call-chain")
    public List<Map<String, Object>> callChain(@RequestBody CallChainRequest req) {
        return queryService.findCallChain(req.getLabel(), req.getDepth(), req.getLimit());
    }

    @PostMapping("/endpoints")
    public List<Map<String, Object>> endpoints(@RequestBody KeywordRequest req) {
        return queryService.findEndpoints(req.getKeyword(), req.getLimit());
    }

    @PostMapping("/table-usage")
    public List<Map<String, Object>> tableUsage(@RequestBody LabelRequest req) {
        return queryService.findTableUsage(req.getLabel(), req.getLimit());
    }

    @PostMapping("/config-usage")
    public List<Map<String, Object>> configUsage(@RequestBody KeywordRequest req) {
        return queryService.findConfigUsage(req.getKeyword(), req.getLimit());
    }

    @PostMapping("/class-methods")
    public List<Map<String, Object>> classMethods(@RequestBody LabelRequest req) {
        return queryService.findClassMethods(req.getLabel(), req.getLimit());
    }

    @PostMapping("/search")
    public List<Map<String, Object>> search(@RequestBody SearchRequest req) {
        return queryService.searchNodes(req.getKeyword(), req.getType(), req.getLimit());
    }
}
