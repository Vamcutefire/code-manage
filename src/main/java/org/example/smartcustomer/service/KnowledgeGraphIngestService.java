package org.example.smartcustomer.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.*;

/**
 * 知识图谱导入服务。
 *
 * 输入：IDEA 插件导出的 knowledge_graph.json
 * 流程：解析 JSON → 创建约束 → 批量导入节点 → 批量导入边
 *
 * 图谱结构：
 *  - 节点 Label：14 种类型（Project/File/Class/Method/Endpoint/Table...）
 *  - 关系 Type：21 种类型（CONTAINS_FILE/CALLS/USES_TABLE/EXPOSES...）
 */
@Slf4j
@Service
public class KnowledgeGraphIngestService {

    private final CodeIndexConfig config;
    private final Driver neo4jDriver;
    private final ObjectMapper mapper = new ObjectMapper();
    private final String systemCode = "ats-avd";

    public KnowledgeGraphIngestService(CodeIndexConfig config, Driver neo4jDriver) {
        this.config = config;
        this.neo4jDriver = neo4jDriver;
    }

    public int ingestAll(boolean rebuild) {
        File file = new File(config.getKnowledgeGraphPath());
        if (!file.exists()) {
            throw new IllegalStateException("knowledge_graph.json 不存在: " + file.getAbsolutePath());
        }

        log.info("开始解析 knowledge_graph.json: {}", file.getAbsolutePath());
        try {
            JsonNode root = mapper.readTree(file);
            JsonNode nodes = root.path("nodes");
            JsonNode edges = root.path("edges");
            log.info("解析完成: {} 个节点, {} 条边", nodes.size(), edges.size());

            try (Session session = neo4jDriver.session()) {
                if (rebuild) {
                    log.info("清空已有图谱...");
                    session.run("MATCH (n) DETACH DELETE n").consume();
                }
                createConstraints(session);
                int nodeCount = ingestNodes(session, nodes);
                int edgeCount = ingestEdges(session, edges);
                log.info("知识图谱导入完成: {} 节点, {} 边", nodeCount, edgeCount);
                return nodeCount;
            }
        } catch (Exception e) {
            throw new RuntimeException("导入知识图谱失败: " + e.getMessage(), e);
        }
    }

    private void createConstraints(Session session) {
        String[] labels = {"Project", "File", "Class", "Interface", "Method", "Field",
            "Parameter", "Endpoint", "Table", "ConfigKey", "ConfigValue",
            "ExternalApi", "RedisOperation", "ThreadPool", "AopAdvice",
            "MQTopic", "ScheduledJob", "SemanticTag", "Dependency",
            "Import", "Type", "Annotation", "UnknownValue"};
        for (String label : labels) {
            try {
                session.run("CREATE CONSTRAINT IF NOT EXISTS FOR (n:" + label
                    + ") REQUIRE n.id IS UNIQUE").consume();
            } catch (Exception e) {
                log.warn("创建约束失败 {}: {}", label, e.getMessage());
            }
        }
    }

    private int ingestNodes(Session session, JsonNode nodes) {
        int batchSize = 500;
        int total = 0;
        List<JsonNode> batch = new ArrayList<>(batchSize);

        for (JsonNode node : nodes) {
            batch.add(node);
            if (batch.size() == batchSize) {
                total += ingestNodeBatch(session, batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            total += ingestNodeBatch(session, batch);
        }
        log.info("节点导入完成: {}", total);
        return total;
    }

    private int ingestNodeBatch(Session session, List<JsonNode> batch) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (JsonNode node : batch) {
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

        // MERGE 基础节点 + 设置属性（含 system 和 properties）
        session.run(
            "UNWIND $rows AS row MERGE (n {id: row.id}) " +
            "SET n.label = row.label, n.type = row.type, n.system = row.system, " +
            "    n += row.properties",
            Map.of("rows", rows)).consume();

        // 按类型打 Label（Cypher 不支持参数化 Label，需拼接，已做 sanitize）
        for (JsonNode node : batch) {
            String type = sanitizeLabel(node.path("type").asText("Unknown"));
            String id = node.path("id").asText("");
            session.run("MATCH (n {id: $id}) SET n:" + type, Map.of("id", id)).consume();
        }

        log.info("已导入节点累计: {}", totalNodesSoFar.addAndGet(batch.size()));
        return batch.size();
    }

    private final java.util.concurrent.atomic.AtomicInteger totalNodesSoFar = new java.util.concurrent.atomic.AtomicInteger(0);

    private int ingestEdges(Session session, JsonNode edges) {
        int batchSize = 500;
        int total = 0;
        // 按边类型分组，每组批量处理
        Map<String, List<JsonNode>> byType = new HashMap<>();
        for (JsonNode edge : edges) {
            String type = sanitizeLabel(edge.path("type").asText("RELATED"));
            byType.computeIfAbsent(type, k -> new ArrayList<>()).add(edge);
        }

        for (Map.Entry<String, List<JsonNode>> entry : byType.entrySet()) {
            String relType = entry.getKey();
            List<JsonNode> all = entry.getValue();
            for (int i = 0; i < all.size(); i += batchSize) {
                int end = Math.min(i + batchSize, all.size());
                List<JsonNode> batch = all.subList(i, end);
                total += ingestEdgeBatch(session, batch, relType);
            }
        }
        log.info("边导入完成: {}", total);
        return total;
    }

    private int ingestEdgeBatch(Session session, List<JsonNode> batch, String relType) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (JsonNode edge : batch) {
            Map<String, Object> row = new HashMap<>();
            row.put("fromId", edge.path("from").asText(""));
            row.put("toId", edge.path("to").asText(""));
            row.put("label", edge.has("label") && !edge.path("label").isNull()
                ? edge.path("label").asText("") : "");
            row.put("line", edge.has("line") && !edge.path("line").isNull()
                ? edge.path("line").asInt(0) : 0);
            row.put("confidence", edge.has("confidence")
                ? edge.path("confidence").asDouble(1.0) : 1.0);
            // 导入边溯源属性
            row.put("sourceType", edge.has("sourceType") && !edge.path("sourceType").isNull()
                ? edge.path("sourceType").asText("EXTRACTED") : "EXTRACTED");
            row.put("evidence", edge.has("evidence") && !edge.path("evidence").isNull()
                ? edge.path("evidence").asText("") : "");
            row.put("inferenceType", edge.has("inferenceType") && !edge.path("inferenceType").isNull()
                ? edge.path("inferenceType").asText("EXTRACTED") : "EXTRACTED");
            rows.add(row);
        }

        // 用真实关系类型（relType 已 sanitize）
        session.run(
            "UNWIND $rows AS row " +
            "MATCH (a {id: row.fromId}), (b {id: row.toId}) " +
            "MERGE (a)-[r:" + relType + "]->(b) " +
            "SET r.label = row.label, r.line = row.line, r.confidence = row.confidence, " +
            "    r.sourceType = row.sourceType, r.evidence = row.evidence, r.inferenceType = row.inferenceType",
            Map.of("rows", rows)).consume();

        log.info("已导入边累计: {} (类型: {})", totalEdgesSoFar.addAndGet(batch.size()), relType);
        return batch.size();
    }

    private final java.util.concurrent.atomic.AtomicInteger totalEdgesSoFar = new java.util.concurrent.atomic.AtomicInteger(0);

    private String sanitizeLabel(String type) {
        if (type == null || type.isEmpty()) return "Unknown";
        return type.replaceAll("[^A-Za-z0-9_]", "_");
    }

    public Map<String, Long> getStats() {
        try (Session session = neo4jDriver.session()) {
            long nodes = session.run("MATCH (n) RETURN count(n) AS c")
                .single().get("c").asLong();
            long edges = session.run("MATCH ()-[r]->() RETURN count(r) AS c")
                .single().get("c").asLong();
            return Map.of("nodes", nodes, "edges", edges);
        }
    }
}
