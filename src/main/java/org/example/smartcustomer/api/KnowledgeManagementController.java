package org.example.smartcustomer.api;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.entity.BusinessGlossary;
import org.example.smartcustomer.entity.IntentDict;
import org.example.smartcustomer.entity.SystemRegistry;
import org.example.smartcustomer.service.KnowledgeManagementService;
import org.example.smartcustomer.service.KnowledgeManagementService.GlossaryInput;
import org.example.smartcustomer.service.KnowledgeManagementService.IntentInput;
import org.example.smartcustomer.service.SystemImportService;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 知识管理接口。
 * 提供系统列表、业务词汇 CRUD、意图词典 CRUD。
 * 对话页面通过这些接口在线修改数据，实时生效。
 */
@Slf4j
@RestController
@RequestMapping("/api/km")
public class KnowledgeManagementController {

    private final KnowledgeManagementService kmService;
    private final SystemImportService importService;

    public KnowledgeManagementController(KnowledgeManagementService kmService,
                                          SystemImportService importService) {
        this.kmService = kmService;
        this.importService = importService;
    }

    // ============ 系统导入 ============

    /**
     * 导入/重新导入系统数据。
     * 全量: 先清空旧数据再导入
     * 增量: 只更新/新增
     */
    @PostMapping("/import")
    public SystemImportService.ImportResult importSystem(@RequestBody SystemImportService.ImportRequest req) {
        log.info("导入系统: {} (全量={})", req.getSystemCode(), req.isFullImport());
        return importService.importSystem(req);
    }

    /** 获取系统的导入文件清单及缺失情况 */
    @GetMapping("/import-files")
    public List<org.example.smartcustomer.entity.SystemImportFile> getImportFiles(@RequestParam String systemCode) {
        return importService.getImportFileList(systemCode);
    }

    // ============ 系统 ============

    @GetMapping("/systems")
    public List<SystemRegistry> listSystems() {
        return kmService.listSystems();
    }

    // ============ 业务词汇 ============

    @GetMapping("/glossary")
    public List<BusinessGlossary> listGlossary(@RequestParam(defaultValue = "ats-avd") String systemCode) {
        return kmService.listGlossary(systemCode);
    }

    @PostMapping("/glossary")
    public BusinessGlossary saveGlossary(@RequestBody GlossaryInput input) {
        log.info("保存词汇: {} (system={})", input.getTerm(), input.getSystemCode());
        return kmService.saveGlossary(input);
    }

    @DeleteMapping("/glossary")
    public Map<String, Object> deleteGlossary(@RequestParam String systemCode, @RequestParam String term) {
        kmService.deleteGlossary(systemCode, term);
        return Map.of("success", true);
    }

    @GetMapping("/glossary/export")
    public Map<String, Object> exportGlossary(@RequestParam(defaultValue = "ats-avd") String systemCode) {
        return kmService.exportGlossary(systemCode);
    }

    // ============ 意图词典 ============

    @GetMapping("/intents")
    public List<IntentDict> listIntents(@RequestParam(defaultValue = "ats-avd") String systemCode,
                                         @RequestParam(required = false) String source) {
        List<IntentDict> all = kmService.listIntents(systemCode);
        if (source != null && !source.isEmpty()) {
            return all.stream().filter(i -> source.equals(i.getSource())).collect(java.util.stream.Collectors.toList());
        }
        return all;
    }

    @PostMapping("/intents")
    public IntentDict saveIntent(@RequestBody IntentInput input) {
        log.info("保存意图: {} (scope={})", input.getIntent(), input.getScope());
        return kmService.saveIntent(input);
    }

    @DeleteMapping("/intents")
    public Map<String, Object> deleteIntent(@RequestParam String systemCode,
                                             @RequestParam String intent,
                                             @RequestParam String scope) {
        kmService.deleteIntent(systemCode, intent, scope);
        return Map.of("success", true);
    }

    /** 意图匹配（查询用） */
    @PostMapping("/intents/match")
    public List<IntentDict> matchIntents(@RequestBody MatchRequest req) {
        return kmService.matchIntents(req.getSystemCode(), req.getQuery());
    }

    @Data
    public static class MatchRequest {
        private String systemCode = "ats-avd";
        private String query;
    }
}
