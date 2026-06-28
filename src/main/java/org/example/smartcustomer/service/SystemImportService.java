package org.example.smartcustomer.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.entity.BusinessGlossary;
import org.example.smartcustomer.entity.IntentDict;
import org.example.smartcustomer.entity.SystemRegistry;
import org.example.smartcustomer.repository.BusinessGlossaryRepository;
import org.example.smartcustomer.repository.IntentDictRepository;
import org.example.smartcustomer.repository.SystemRegistryRepository;
import org.example.smartcustomer.repository.SystemImportFileRepository;
import org.example.smartcustomer.entity.SystemImportFile;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.neo4j.driver.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.File;
import java.math.BigDecimal;
import java.util.*;

/**
 * 系统数据导入服务。
 *
 * 导入一个系统的全部数据文件:
 *   code_index.json       → L1/L3 符号表（内存加载，通过 CodeIndexConfig 路径）
 *   knowledge_graph.json  → Neo4j（节点带 system 属性）
 *   system_index.json     → L1 符号表（内存加载）
 *   intent_seed.json      → javadoc 缓存
 *   semantic_documents.json → Qdrant（带 systemCode）
 *   intent_dict.json      → MySQL intent_dict 表
 *   business_glossary.json → MySQL business_glossary 表
 *
 * 支持全量和增量:
 *   全量: 先清空该系统的旧数据，再导入
 *   增量: 只更新/新增，不删除已有数据
 */
@Slf4j
@Service
public class SystemImportService {

    private final SystemRegistryRepository systemRepo;
    private final IntentDictRepository intentRepo;
    private final BusinessGlossaryRepository glossaryRepo;
    private final SystemImportFileRepository importFileRepo;
    private final Driver neo4jDriver;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper mapper = new ObjectMapper();
    private final SemanticDocIngestService semanticDocIngestService;
    private final CodeIndexConfig codeIndexConfig;

    public SystemImportService(SystemRegistryRepository systemRepo,
                                IntentDictRepository intentRepo,
                                BusinessGlossaryRepository glossaryRepo,
                                SystemImportFileRepository importFileRepo,
                                Driver neo4jDriver,
                                TransactionTemplate transactionTemplate,
                                SemanticDocIngestService semanticDocIngestService,
                                CodeIndexConfig codeIndexConfig) {
        this.systemRepo = systemRepo;
        this.intentRepo = intentRepo;
        this.glossaryRepo = glossaryRepo;
        this.importFileRepo = importFileRepo;
        this.neo4jDriver = neo4jDriver;
        this.transactionTemplate = transactionTemplate;
        this.semanticDocIngestService = semanticDocIngestService;
        this.codeIndexConfig = codeIndexConfig;
    }

    // ==================== 导入流程 ====================

    /**
     * 导入系统数据。
     */
    public ImportResult importSystem(ImportRequest request) {
        log.info("开始导入系统: {} (全量={})", request.getSystemCode(), request.isFullImport());
        ImportResult result = new ImportResult();
        result.setSystemCode(request.getSystemCode());

        // Step 0: 注册/更新系统
        registerSystem(request);

        // 全量导入时先清空旧数据
        if (request.isFullImport()) {
            cleanupSystemData(request.getSystemCode());
        }

        // Step 1: 导入知识图谱 → Neo4j
        if (request.getKnowledgeGraphPath() != null) {
            try {
                int count = importKnowledgeGraph(request.getKnowledgeGraphPath(), request.getSystemCode());
                result.setNeo4jNodes(count);
                result.getSteps().add("✅ 知识图谱 → Neo4j: " + count + " 节点");
                recordImportFile(request.getSystemCode(), "knowledge_graph", request.getKnowledgeGraphPath(), "imported", "Neo4j");
            } catch (Exception e) {
                result.getSteps().add("❌ 知识图谱导入失败: " + e.getMessage());
                log.error("知识图谱导入失败", e);
                recordImportFile(request.getSystemCode(), "knowledge_graph", request.getKnowledgeGraphPath(), "failed", "Neo4j");
            }
        } else {
            recordImportFile(request.getSystemCode(), "knowledge_graph", null, "missing", "Neo4j");
        }

        // Step 2: 导入意图词典 → MySQL
        if (request.getIntentDictPath() != null) {
            try {
                int count = importIntentDict(request.getIntentDictPath(), request.getSystemCode(), request.isFullImport());
                result.setIntentDictCount(count);
                result.getSteps().add("✅ 意图词典 → MySQL: " + count + " 条");
                recordImportFile(request.getSystemCode(), "intent_dict", request.getIntentDictPath(), "imported", "MySQL");
            } catch (Exception e) {
                result.getSteps().add("❌ 意图词典导入失败: " + e.getMessage());
                log.error("意图词典导入失败", e);
                recordImportFile(request.getSystemCode(), "intent_dict", request.getIntentDictPath(), "failed", "MySQL");
            }
        } else {
            recordImportFile(request.getSystemCode(), "intent_dict", null, "missing", "MySQL");
        }

        // Step 3: 导入业务词汇 → MySQL
        if (request.getGlossaryPath() != null) {
            try {
                int count = importGlossary(request.getGlossaryPath(), request.getSystemCode());
                result.setGlossaryCount(count);
                result.getSteps().add("✅ 业务词汇 → MySQL: " + count + " 条");
                recordImportFile(request.getSystemCode(), "business_glossary", request.getGlossaryPath(), "imported", "MySQL");
            } catch (Exception e) {
                result.getSteps().add("❌ 业务词汇导入失败: " + e.getMessage());
                log.error("业务词汇导入失败", e);
                recordImportFile(request.getSystemCode(), "business_glossary", request.getGlossaryPath(), "failed", "MySQL");
            }
        } else {
            recordImportFile(request.getSystemCode(), "business_glossary", null, "missing", "MySQL");
        }

        // Step 4: 语义文档 → Qdrant（依赖 embedding API，失败不阻塞其他步骤）
        if (request.getSemanticDocumentsPath() != null) {
            try {
                int count = semanticDocIngestService.ingestAll(request.isFullImport());
                result.setSemanticDocsCount(count);
                result.getSteps().add("✅ 语义文档 → Qdrant: " + count + " 个文档");
                recordImportFile(request.getSystemCode(), "semantic_documents", request.getSemanticDocumentsPath(), "imported", "Qdrant");
            } catch (Exception e) {
                result.getSteps().add("⚠️ 语义文档导入失败（embedding API 可能不可用）: " + e.getMessage());
                log.warn("语义文档导入失败", e);
                recordImportFile(request.getSystemCode(), "semantic_documents", request.getSemanticDocumentsPath(), "pending", "Qdrant");
            }
        } else {
            recordImportFile(request.getSystemCode(), "semantic_documents", null, "missing", "Qdrant");
        }

        // Step 5: 外部调用与配置目录 → Neo4j
        if (request.getExternalCallsPath() != null) {
            try {
                int count = importExternalCalls(request.getExternalCallsPath(), request.getSystemCode());
                result.getSteps().add("✅ external_calls → Neo4j: " + count + " 条");
                recordImportFile(request.getSystemCode(), "external_calls", request.getExternalCallsPath(), "imported", "Neo4j");
            } catch (Exception e) {
                result.getSteps().add("❌ external_calls 导入失败: " + e.getMessage());
                log.error("external_calls 导入失败", e);
                recordImportFile(request.getSystemCode(), "external_calls", request.getExternalCallsPath(), "failed", "Neo4j");
            }
        } else {
            recordImportFile(request.getSystemCode(), "external_calls", null, "missing", "Neo4j");
        }

        if (request.getConfigCatalogPath() != null) {
            try {
                int count = importConfigCatalog(request.getConfigCatalogPath(), request.getSystemCode());
                result.getSteps().add("✅ config_catalog → Neo4j: " + count + " 条");
                recordImportFile(request.getSystemCode(), "config_catalog", request.getConfigCatalogPath(), "imported", "Neo4j");
            } catch (Exception e) {
                result.getSteps().add("❌ config_catalog 导入失败: " + e.getMessage());
                log.error("config_catalog 导入失败", e);
                recordImportFile(request.getSystemCode(), "config_catalog", request.getConfigCatalogPath(), "failed", "Neo4j");
            }
        } else {
            recordImportFile(request.getSystemCode(), "config_catalog", null, "missing", "Neo4j");
        }

        // Step 6: code_index / system_index / intent_seed 路径动态更新
        updateConfigPaths(request);
        if (request.getCodeIndexPath() != null) {
            recordImportFile(request.getSystemCode(), "code_index", request.getCodeIndexPath(), "imported", "内存(CodeIndexConfig)");
        } else {
            recordImportFile(request.getSystemCode(), "code_index", null, "missing", "内存(CodeIndexConfig)");
        }
        if (request.getSystemIndexPath() != null) {
            recordImportFile(request.getSystemCode(), "system_index", request.getSystemIndexPath(), "imported", "内存(CodeIndexConfig)");
        } else {
            recordImportFile(request.getSystemCode(), "system_index", null, "missing", "内存(CodeIndexConfig)");
        }
        if (request.getIntentSeedPath() != null) {
            recordImportFile(request.getSystemCode(), "intent_seed", request.getIntentSeedPath(), "imported", "内存(javadoc缓存)");
        } else {
            recordImportFile(request.getSystemCode(), "intent_seed", null, "missing", "内存(javadoc缓存)");
        }

        // Step 7: 语义覆盖 → Neo4j（人工修正的图谱关系）
        if (request.getSemanticOverridesPath() != null) {
            try {
                int count = importSemanticOverrides(request.getSemanticOverridesPath(), request.getSystemCode());
                result.getSteps().add("✅ 语义覆盖 → Neo4j: " + count + " 条人工修正");
                recordImportFile(request.getSystemCode(), "semantic_overrides", request.getSemanticOverridesPath(), "imported", "Neo4j");
            } catch (Exception e) {
                result.getSteps().add("❌ 语义覆盖导入失败: " + e.getMessage());
                recordImportFile(request.getSystemCode(), "semantic_overrides", request.getSemanticOverridesPath(), "failed", "Neo4j");
            }
        } else {
            recordImportFile(request.getSystemCode(), "semantic_overrides", null, "missing", "Neo4j");
        }

        result.setSuccess(true);
        result.setSummary(String.format("系统 %s 导入完成: Neo4j %d 节点, 意图 %d 条, 词汇 %d 条, 语义文档 %d 个",
            request.getSystemCode(), result.getNeo4jNodes(), result.getIntentDictCount(),
            result.getGlossaryCount(), result.getSemanticDocsCount()));
        log.info(result.getSummary());
        return result;
    }

    /** 记录文件导入状态到 system_import_files 表 */
    private void recordImportFile(String systemCode, String fileType, String filePath, String status, String storageTarget) {
        transactionTemplate.execute(t -> {
            SystemImportFile file = importFileRepo.findBySystemCodeAndFileType(systemCode, fileType);
            if (file == null) file = new SystemImportFile();
            file.setSystemCode(systemCode);
            file.setFileType(fileType);
            file.setFilePath(filePath);
            file.setImportStatus(status);
            file.setStorageTarget(storageTarget);
            if ("imported".equals(status)) {
                file.setImportedAt(new java.sql.Timestamp(System.currentTimeMillis()));
            }
            importFileRepo.save(file);
            return null;
        });
    }

    /** 获取系统的文件清单 */
    public List<SystemImportFile> getImportFileList(String systemCode) {
        return importFileRepo.findBySystemCode(systemCode);
    }

    /** 动态更新 CodeIndexConfig 路径，无需重启应用 */
    private void updateConfigPaths(ImportRequest request) {
        if (request.getCodeIndexPath() != null) {
            codeIndexConfig.setCodeIndexPath(request.getCodeIndexPath());
        }
        if (request.getSystemIndexPath() != null) {
            codeIndexConfig.setSystemIndexPath(request.getSystemIndexPath());
        }
        if (request.getKnowledgeGraphPath() != null) {
            codeIndexConfig.setKnowledgeGraphPath(request.getKnowledgeGraphPath());
        }
        if (request.getSemanticDocumentsPath() != null) {
            codeIndexConfig.setSemanticDocumentsPath(request.getSemanticDocumentsPath());
        }
        if (request.getIntentDictPath() != null) {
            codeIndexConfig.setIntentDictPath(request.getIntentDictPath());
        }
        log.info("已动态更新 CodeIndexConfig 路径: codeIndex={}, systemIndex={}, kg={}, semantic={}, intentDict={}",
            codeIndexConfig.getCodeIndexPath(), codeIndexConfig.getSystemIndexPath(),
            codeIndexConfig.getKnowledgeGraphPath(), codeIndexConfig.getSemanticDocumentsPath(),
            codeIndexConfig.getIntentDictPath());
    }

    /** 导入语义覆盖（人工修正的图谱关系）到 Neo4j */
    private int importSemanticOverrides(String filePath, String systemCode) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) throw new IllegalStateException("文件不存在: " + filePath);

        JsonNode root = mapper.readTree(file);
        JsonNode overrides = root.path("overrides");
        if (!overrides.isArray()) return 0;

        int count = 0;
        try (Session session = neo4jDriver.session()) {
            for (JsonNode override : overrides) {
                String targetNode = override.path("targetNode").asText("");
                if (targetNode.isEmpty()) continue;
                JsonNode addRelations = override.path("addRelations");
                if (!addRelations.isArray()) continue;
                for (JsonNode rel : addRelations) {
                    String type = sanitizeLabel(rel.path("type").asText("RELATED"));
                    String target = rel.path("target").asText("");
                    String reason = rel.path("reason").asText("");
                    if (target.isEmpty()) continue;
                    try {
                        session.run(
                            "MATCH (a {label: $fromLabel, system: $sys}), (b {label: $toLabel, system: $sys}) " +
                            "MERGE (a)-[r:" + type + "]->(b) SET r.source = 'semantic-override', r.reason = $reason",
                            Map.of("fromLabel", targetNode, "toLabel", target, "sys", systemCode, "reason", reason)
                        ).consume();
                        count++;
                    } catch (Exception e) {
                        log.warn("语义覆盖导入失败: {} -> {}: {}", targetNode, target, e.getMessage());
                    }
                }
            }
        }
        return count;
    }

    // ==================== Step 0: 注册系统 ====================

    public void registerSystem(ImportRequest req) {
        transactionTemplate.execute(status -> {
            SystemRegistry system = systemRepo.findBySystemCode(req.getSystemCode())
                .orElse(new SystemRegistry());
            system.setSystemCode(req.getSystemCode());
            system.setSystemName(req.getSystemName() != null ? req.getSystemName() : req.getSystemCode());
            system.setRepoPath(req.getRepoPath());
            system.setDescription(req.getDescription());
            system.setAliases(req.getAliases());
            system.setDomains(req.getDomains());
            system.setOwner(req.getOwner());
            system.setEnv(req.getEnv());
            system.setStatus("active");
            systemRepo.save(system);
            return null;
        });
    }

    // ==================== Step 1: 知识图谱 → Neo4j ====================

    private int importKnowledgeGraph(String filePath, String systemCode) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) throw new IllegalStateException("文件不存在: " + filePath);

        JsonNode root = mapper.readTree(file);
        JsonNode nodes = root.path("nodes");
        JsonNode edges = root.path("edges");
        log.info("解析 knowledge_graph.json: {} 节点, {} 边", nodes.size(), edges.size());

        // 全量时先删除该系统的节点
        try (Session session = neo4jDriver.session()) {
            session.run("MATCH (n {system: $sys}) DETACH DELETE n",
                Map.of("sys", systemCode)).consume();
        }

        // 创建约束
        try (Session session = neo4jDriver.session()) {
            for (String label : new String[]{"Project","File","Class","Interface","Method","Field",
                "Parameter","Endpoint","Table","ConfigKey","ConfigValue","ExternalApi","RedisOperation",
                "ThreadPool","AopAdvice","MQTopic","ScheduledJob","SemanticTag","Dependency",
                "Import","Type","Annotation","UnknownValue"}) {
                try {
                    session.run("CREATE CONSTRAINT IF NOT EXISTS FOR (n:" + label + ") REQUIRE n.id IS UNIQUE").consume();
                } catch (Exception e) { /* 忽略 */ }
            }
        }

        // 导入节点（批量）
        int nodeCount = 0;
        List<JsonNode> nodeList = new ArrayList<>();
        for (JsonNode n : nodes) nodeList.add(n);
        int batchSize = 500;
        try (Session session = neo4jDriver.session()) {
            for (int i = 0; i < nodeList.size(); i += batchSize) {
                int end = Math.min(i + batchSize, nodeList.size());
                List<Map<String, Object>> rows = new ArrayList<>();
                for (int j = i; j < end; j++) {
                    JsonNode node = nodeList.get(j);
                    Map<String, Object> row = new HashMap<>();
                    row.put("id", node.path("id").asText(""));
                    row.put("label", node.path("label").asText(""));
                    row.put("type", node.path("type").asText("Unknown"));
                    row.put("system", systemCode);
                    // 导入节点 properties（semanticDocument / javadoc / name / className 等）
                    Map<String, String> props = new LinkedHashMap<>();
                    JsonNode propsNode = node.path("properties");
                    if (propsNode.isObject()) {
                        propsNode.fields().forEachRemaining(entry ->
                            props.put(entry.getKey(), entry.getValue().asText("")));
                    }
                    row.put("properties", props);
                    rows.add(row);
                }
                session.run("UNWIND $rows AS row MERGE (n {id: row.id}) " +
                    "SET n.label = row.label, n.type = row.type, n.system = row.system, n += row.properties",
                    Map.of("rows", rows)).consume();
                // 打标签
                for (int j = i; j < end; j++) {
                    String type = sanitizeLabel(nodeList.get(j).path("type").asText("Unknown"));
                    String id = nodeList.get(j).path("id").asText("");
                    session.run("MATCH (n {id: $id}) SET n:" + type, Map.of("id", id)).consume();
                }
                nodeCount += end - i;
            }
        }

        // 导入边（按类型分组批量）
        Map<String, List<JsonNode>> byType = new HashMap<>();
        for (JsonNode edge : edges) {
            String type = sanitizeLabel(edge.path("type").asText("RELATED"));
            byType.computeIfAbsent(type, k -> new ArrayList<>()).add(edge);
        }

        try (Session session = neo4jDriver.session()) {
            for (Map.Entry<String, List<JsonNode>> entry : byType.entrySet()) {
                String relType = entry.getKey();
                List<JsonNode> all = entry.getValue();
                for (int i = 0; i < all.size(); i += batchSize) {
                    int end = Math.min(i + batchSize, all.size());
                    List<Map<String, Object>> rows = new ArrayList<>();
                    for (int j = i; j < end; j++) {
                        JsonNode edge = all.get(j);
                        Map<String, Object> row = new HashMap<>();
                        row.put("fromId", edge.path("from").asText(""));
                        row.put("toId", edge.path("to").asText(""));
                        row.put("label", edge.has("label") && !edge.path("label").isNull() ? edge.path("label").asText("") : "");
                        row.put("line", edge.has("line") && !edge.path("line").isNull() ? edge.path("line").asInt(0) : 0);
                        row.put("confidence", edge.has("confidence") ? edge.path("confidence").asDouble(1.0) : 1.0);
                        // 导入边溯源属性
                        row.put("sourceType", edge.has("sourceType") && !edge.path("sourceType").isNull() ? edge.path("sourceType").asText("EXTRACTED") : "EXTRACTED");
                        row.put("evidence", edge.has("evidence") && !edge.path("evidence").isNull() ? edge.path("evidence").asText("") : "");
                        row.put("inferenceType", edge.has("inferenceType") && !edge.path("inferenceType").isNull() ? edge.path("inferenceType").asText("EXTRACTED") : "EXTRACTED");
                        rows.add(row);
                    }
                    session.run(
                        "UNWIND $rows AS row MATCH (a {id: row.fromId}), (b {id: row.toId}) " +
                        "MERGE (a)-[r:" + relType + "]->(b) SET r.label = row.label, r.line = row.line, " +
                        "r.confidence = row.confidence, r.sourceType = row.sourceType, " +
                        "r.evidence = row.evidence, r.inferenceType = row.inferenceType",
                        Map.of("rows", rows)).consume();
                }
            }
        }

        return nodeCount;
    }

    private int importExternalCalls(String filePath, String systemCode) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) throw new IllegalStateException("文件不存在: " + filePath);

        JsonNode root = mapper.readTree(file);
        JsonNode calls = firstArray(root, "externalCalls", "calls");
        if (calls == null) return 0;

        List<Map<String, Object>> rows = new ArrayList<>();
        for (JsonNode call : calls) {
            String id = text(call, "id");
            if (id.isEmpty()) {
                id = systemCode + ":external:" + rows.size();
            }
            Map<String, Object> row = new HashMap<>();
            row.put("id", id);
            row.put("system", systemCode);
            row.put("callerMethod", text(call, "callerMethod"));
            row.put("callType", text(call, "callType"));
            row.put("httpMethod", text(call, "httpMethod"));
            row.put("urlLiteral", text(call, "urlLiteral"));
            row.put("pathLiteral", text(call, "pathLiteral"));
            row.put("urlConfigKey", text(call, "urlConfigKey"));
            row.put("serviceName", text(call, "serviceName"));
            row.put("targetSystemCandidate", text(call, "targetSystemCandidate"));
            row.put("targetEndpointCandidate", text(call, "targetEndpointCandidate"));
            row.put("resolutionStatus", text(call, "resolutionStatus", "unresolved"));
            row.put("confidence", call.path("confidence").asDouble(0.5));
            row.put("line", call.path("line").asInt(0));
            rows.add(row);
        }
        if (rows.isEmpty()) return 0;

        try (Session session = neo4jDriver.session()) {
            session.run(
                "UNWIND $rows AS row " +
                "MERGE (x:ExternalCall {id: row.id}) " +
                "SET x.system = row.system, x.label = coalesce(row.targetEndpointCandidate, row.pathLiteral, row.serviceName, row.id), " +
                "    x.type = 'ExternalCall', x.callType = row.callType, x.httpMethod = row.httpMethod, " +
                "    x.urlLiteral = row.urlLiteral, x.pathLiteral = row.pathLiteral, x.urlConfigKey = row.urlConfigKey, " +
                "    x.serviceName = row.serviceName, x.targetSystemCandidate = row.targetSystemCandidate, " +
                "    x.targetEndpointCandidate = row.targetEndpointCandidate, x.resolutionStatus = row.resolutionStatus, " +
                "    x.confidence = row.confidence, x.line = row.line",
                Map.of("rows", rows)).consume();

            session.run(
                "UNWIND $rows AS row " +
                "MATCH (m:Method {label: row.callerMethod, system: $system}), (x:ExternalCall {id: row.id}) " +
                "MERGE (m)-[r:CALLS_EXTERNAL]->(x) SET r.line = row.line, r.confidence = row.confidence",
                Map.of("rows", rows, "system", systemCode)).consume();

            session.run(
                "UNWIND $rows AS row " +
                "WITH row WHERE row.urlConfigKey IS NOT NULL AND row.urlConfigKey <> '' " +
                "MERGE (c:ConfigKey {id: 'ConfigKey:' + row.urlConfigKey}) " +
                "SET c.label = row.urlConfigKey, c.type = 'ConfigKey' " +
                "WITH row, c MATCH (x:ExternalCall {id: row.id}) " +
                "MERGE (x)-[:URL_FROM_CONFIG]->(c)",
                Map.of("rows", rows)).consume();

            session.run(
                "UNWIND $rows AS row " +
                "WITH row WHERE row.pathLiteral IS NOT NULL AND row.pathLiteral <> '' " +
                "MATCH (x:ExternalCall {id: row.id}), (e:Endpoint) " +
                "WHERE e.label CONTAINS row.pathLiteral " +
                "MERGE (x)-[r:RESOLVES_TO]->(e) SET r.confidence = row.confidence",
                Map.of("rows", rows)).consume();
        }
        return rows.size();
    }

    private int importConfigCatalog(String filePath, String systemCode) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) throw new IllegalStateException("文件不存在: " + filePath);

        JsonNode root = mapper.readTree(file);
        JsonNode configs = firstArray(root, "configs", "configKeys");
        if (configs == null) return 0;

        List<Map<String, Object>> rows = new ArrayList<>();
        for (JsonNode config : configs) {
            String key = text(config, "key");
            if (key.isEmpty()) continue;
            Map<String, Object> row = new HashMap<>();
            row.put("id", "ConfigKey:" + key);
            row.put("key", key);
            row.put("system", systemCode);
            row.put("description", text(config, "description"));
            row.put("defaultValue", text(config, "defaultValue"));
            row.put("defaultValueSource", text(config, "defaultValueSource"));
            row.put("sourceType", text(config, "sourceType"));
            row.put("runtimeOverridable", config.path("runtimeOverridable").asBoolean(true));
            row.put("valueStatus", text(config, "valueStatus", "candidate"));
            row.put("usedByMethods", stringList(config.path("usedByMethods")));
            rows.add(row);
        }
        if (rows.isEmpty()) return 0;

        try (Session session = neo4jDriver.session()) {
            session.run(
                "UNWIND $rows AS row " +
                "MERGE (c:ConfigKey {id: row.id}) " +
                "SET c.label = row.key, c.type = 'ConfigKey', c.system = row.system, " +
                "    c.description = row.description, c.defaultValue = row.defaultValue, " +
                "    c.defaultValueSource = row.defaultValueSource, c.sourceType = row.sourceType, " +
                "    c.runtimeOverridable = row.runtimeOverridable, c.valueStatus = row.valueStatus",
                Map.of("rows", rows)).consume();

            session.run(
                "UNWIND $rows AS row " +
                "MATCH (c:ConfigKey {id: row.id}) " +
                "UNWIND row.usedByMethods AS methodLabel " +
                "MATCH (m:Method {label: methodLabel, system: $system}) " +
                "MERGE (m)-[:READS_CONFIG]->(c)",
                Map.of("rows", rows, "system", systemCode)).consume();
        }
        return rows.size();
    }

    // ==================== Step 2: 意图词典 → MySQL ====================

    private int importIntentDict(String filePath, String systemCode, boolean fullImport) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) throw new IllegalStateException("文件不存在: " + filePath);

        JsonNode root = mapper.readTree(file);
        JsonNode intents = root.path("intents");
        if (!intents.isArray()) throw new IllegalStateException("intent_dict.json 格式错误: 缺少 intents 数组");

        return transactionTemplate.execute(status -> {
            int count = 0;
            for (JsonNode intentNode : intents) {
                String intent = intentNode.path("intent").asText("");
                String scope = intentNode.path("scope").asText("endpoint");
                if (intent.isEmpty()) continue;

                // 全量导入时 cleanupSystemData 已清空，跳过 find-delete 避免事务内约束冲突
                // 增量导入时需要先删除同 key 旧记录再插入
                if (!fullImport) {
                    intentRepo.findBySystemCodeAndIntentAndScope(systemCode, intent, scope)
                        .ifPresent(existing -> {
                            intentRepo.delete(existing);
                            intentRepo.flush();
                        });
                }

                IntentDict entity = new IntentDict();
                entity.setSystemCode(systemCode);
                entity.setIntent(intent);
                entity.setIntentType(intentNode.path("intentType").asText("UNKNOWN"));
                entity.setScope(scope);
                entity.setSynonyms(joinList(intentNode.path("synonyms")));
                entity.setKeywords(joinList(intentNode.path("keywords")));
                entity.setEntryPoints(intentNode.path("entryPoints").toString());
                entity.setRelatedTables(joinList(intentNode.path("relatedTables")));
                entity.setRelatedConfigs(joinList(intentNode.path("relatedConfigs")));
                entity.setIntentTags(joinList(intentNode.path("intentTags")));
                entity.setRiskSignals(joinList(intentNode.path("riskSignals")));
                entity.setSource(intentNode.path("source").asText("imported"));
                entity.setReviewStatus(intentNode.path("reviewStatus").asText("unreviewed"));
                intentRepo.save(entity);
                count++;
            }
            return count;
        });
    }

    // ==================== Step 3: 业务词汇 → MySQL ====================

    private int importGlossary(String filePath, String systemCode) throws Exception {
        File file = new File(filePath);
        if (!file.exists()) throw new IllegalStateException("文件不存在: " + filePath);

        JsonNode root = mapper.readTree(file);
        JsonNode terms = root.path("terms");
        if (!terms.isArray()) return 0;

        return transactionTemplate.execute(status -> {
            int count = 0;
            for (JsonNode termNode : terms) {
                String term = termNode.path("term").asText("");
                if (term.isEmpty()) continue;

                BusinessGlossary entity = glossaryRepo.findBySystemCodeAndTerm(systemCode, term)
                    .orElse(new BusinessGlossary());
                entity.setSystemCode(systemCode);
                entity.setTerm(term);
                entity.setMeaning(termNode.path("meaning").asText(""));
                entity.setAliases(joinList(termNode.path("aliases")));
                entity.setConfidence(BigDecimal.valueOf(termNode.path("confidence").asDouble(0.5)));
                entity.setSource(termNode.path("source").asText("imported"));
                entity.setStatus(termNode.path("status").asText("needs-review"));
                glossaryRepo.save(entity);
                count++;
            }
            return count;
        });
    }

    // ==================== 全量清空 ====================

    public void cleanupSystemData(String systemCode) {
        log.info("全量导入: 清空系统 {} 的旧数据", systemCode);
        // MySQL - 用 TransactionTemplate 确保事务
        transactionTemplate.execute(status -> {
            intentRepo.deleteBySystemCode(systemCode);
            glossaryRepo.deleteBySystemCode(systemCode);
            return null;
        });
        // Neo4j
        try (Session session = neo4jDriver.session()) {
            session.run("MATCH (n {system: $sys}) DETACH DELETE n",
                Map.of("sys", systemCode)).consume();
        }
    }

    // ==================== 工具方法 ====================

    private String joinList(JsonNode node) {
        if (node == null || !node.isArray()) return "";
        List<String> list = new ArrayList<>();
        for (JsonNode n : node) list.add(n.asText(""));
        return String.join(",", list);
    }

    private String sanitizeLabel(String type) {
        if (type == null || type.isEmpty()) return "Unknown";
        return type.replaceAll("[^A-Za-z0-9_]", "_");
    }

    // ==================== DTO ====================

    @Data
    public static class ImportRequest {
        private String systemCode;
        private String systemName;
        private String repoPath;
        private String description;
        private String aliases;
        private String domains;
        private String owner;
        private String env;
        private boolean fullImport = true;
        // 文件路径
        private String codeIndexPath;
        private String knowledgeGraphPath;
        private String systemIndexPath;
        private String intentSeedPath;
        private String semanticDocumentsPath;
        private String externalCallsPath;
        private String configCatalogPath;
        private String intentDictPath;
        private String glossaryPath;
        private String semanticOverridesPath;
    }

    @Data
    public static class ImportResult {
        private String systemCode;
        private boolean success;
        private String summary;
        private int neo4jNodes;
        private int intentDictCount;
        private int glossaryCount;
        private int semanticDocsCount;
        private List<String> steps = new ArrayList<>();
    }

    private JsonNode firstArray(JsonNode root, String... names) {
        for (String name : names) {
            JsonNode node = root.path(name);
            if (node.isArray()) return node;
        }
        return null;
    }

    private String text(JsonNode node, String field) {
        return text(node, field, "");
    }

    private String text(JsonNode node, String field, String defaultValue) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) return defaultValue;
        return value.asText(defaultValue);
    }

    private List<String> stringList(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            String value = item.asText("");
            if (!value.isBlank()) values.add(value);
        }
        return values;
    }
}
