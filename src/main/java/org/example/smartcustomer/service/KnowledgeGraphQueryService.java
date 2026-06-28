package org.example.smartcustomer.service;

import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.*;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 知识图谱查询服务。
 *
 * 提供关系检索能力，补充向量库的语义检索：
 *  - 调用链查询（谁调用了 X / X 调用了谁）
 *  - 类的继承/实现关系
 *  - API 端点 → 处理方法 → 调用链
 *  - 数据库表 → 使用方
 *  - 配置项 → 使用方
 */
@Slf4j
@Service
public class KnowledgeGraphQueryService {

    private final Driver neo4jDriver;

    public KnowledgeGraphQueryService(Driver neo4jDriver) {
        this.neo4jDriver = neo4jDriver;
    }

    /** 查询某方法/类的直接调用者（谁调用了它） */
    public List<Map<String, Object>> findCallers(String nodeLabel, int limit) {
        String query =
            "MATCH (caller)-[r:CALLS]->(m:Method {label: $label}) " +
            "RETURN caller.label AS caller, type(r) AS relType, r.line AS line, " +
            "       caller.type AS callerType " +
            "LIMIT $limit";
        return runQuery(query, Map.of("label", nodeLabel, "limit", limit));
    }

    /** 查询某方法调用了哪些方法 */
    public List<Map<String, Object>> findCallees(String nodeLabel, int limit) {
        String query =
            "MATCH (m:Method {label: $label})-[r:CALLS]->(callee:Method) " +
            "RETURN callee.label AS callee, type(r) AS relType, r.line AS line, " +
            "       callee.type AS calleeType " +
            "LIMIT $limit";
        return runQuery(query, Map.of("label", nodeLabel, "limit", limit));
    }

    /** 查询调用链（多跳，最多 depth 跳） */
    public List<Map<String, Object>> findCallChain(String methodLabel, int depth, int limit) {
        String query =
            "MATCH path = (start:Method {label: $label})-[:CALLS*1.." + depth + "]->(target:Method) " +
            "RETURN [n IN nodes(path) | n.label] AS chain, " +
            "       length(path) AS hops " +
            "LIMIT $limit";
        return runQuery(query, Map.of("label", methodLabel, "limit", limit));
    }

    /** 查询 API 端点及其处理方法（同时搜索 label、description、javadoc 属性） */
    public List<Map<String, Object>> findEndpoints(String keyword, int limit) {
        String query =
            "MATCH (e:Endpoint)-[:HANDLED_BY]->(m:Method) " +
            "WHERE e.label CONTAINS $keyword " +
            "   OR e.description CONTAINS $keyword " +
            "   OR e.javadoc CONTAINS $keyword " +
            "RETURN DISTINCT e.label AS endpoint, m.label AS handler, m.type AS handlerType " +
            "LIMIT $limit";
        return runQuery(query, Map.of("keyword", keyword, "limit", limit));
    }

    /** 查询哪些方法使用了某个数据库表 */
    public List<Map<String, Object>> findTableUsage(String tableName, int limit) {
        String query =
            "MATCH (t:Table {label: $tableName})<-[:USES_TABLE]-(p) " +
            "RETURN p.label AS user, p.type AS userType " +
            "LIMIT $limit";
        return runQuery(query, Map.of("tableName", tableName, "limit", limit));
    }

    /** 查询哪些方法读取了某个配置项 */
    public List<Map<String, Object>> findConfigUsage(String configKey, int limit) {
        String query =
            "MATCH (c:ConfigKey)-[r:READS_CONFIG|DEFINES_CONFIG]-(m) " +
            "WHERE c.label CONTAINS $key " +
            "RETURN c.label AS configKey, m.label AS user, m.type AS userType " +
            "LIMIT $limit";
        return runQuery(query, Map.of("key", configKey, "limit", limit));
    }

    /** 查询某个类的所有方法 */
    public List<Map<String, Object>> findClassMethods(String classLabel, int limit) {
        String query =
            "MATCH (c:Class {label: $label})-[:CONTAINS_METHOD]->(m:Method) " +
            "RETURN m.label AS method " +
            "LIMIT $limit";
        return runQuery(query, Map.of("label", classLabel, "limit", limit));
    }

    /** 查询 Redis 操作的使用方 */
    public List<Map<String, Object>> findRedisUsage(int limit) {
        String query =
            "MATCH (m:Method)-[:USES_REDIS]->(r:RedisOperation) " +
            "RETURN m.label AS method, r.label AS operation " +
            "LIMIT $limit";
        return runQuery(query, Map.of("limit", limit));
    }

    /** 通用节点搜索（按 label 模糊匹配） */
    public List<Map<String, Object>> searchNodes(String keyword, String type, int limit) {
        StringBuilder query = new StringBuilder("MATCH (n) WHERE n.label CONTAINS $keyword ");
        if (type != null && !type.isEmpty()) {
            query.append("AND n.type = $type ");
        }
        query.append("RETURN n.label AS label, n.type AS type, n.id AS id LIMIT $limit");
        Map<String, Object> params = new HashMap<>();
        params.put("keyword", keyword);
        params.put("limit", limit);
        if (type != null && !type.isEmpty()) {
            params.put("type", type);
        }
        return runQuery(query.toString(), params);
    }

    /** 图谱统计 */
    public Map<String, Object> getStats() {
        try (Session session = neo4jDriver.session()) {
            long nodes = session.run("MATCH (n) RETURN count(n) AS c").single().get("c").asLong();
            long edges = session.run("MATCH ()-[r]->() RETURN count(r) AS c").single().get("c").asLong();

            // 按节点类型统计
            List<Map<String, Object>> nodeTypes = new ArrayList<>();
            Result result = session.run("MATCH (n) RETURN n.type AS type, count(n) AS count ORDER BY count DESC");
            while (result.hasNext()) {
                Record r = result.next();
                nodeTypes.add(Map.of("type", r.get("type").asString(), "count", r.get("count").asLong()));
            }

            // 按关系类型统计
            List<Map<String, Object>> edgeTypes = new ArrayList<>();
            Result er = session.run("MATCH ()-[r]->() RETURN type(r) AS type, count(r) AS count ORDER BY count DESC");
            while (er.hasNext()) {
                Record r = er.next();
                edgeTypes.add(Map.of("type", r.get("type").asString(), "count", r.get("count").asLong()));
            }

            return Map.of("nodes", nodes, "edges", edges, "nodeTypes", nodeTypes, "edgeTypes", edgeTypes);
        }
    }

    private List<Map<String, Object>> runQuery(String query, Map<String, Object> params) {
        List<Map<String, Object>> results = new ArrayList<>();
        try (Session session = neo4jDriver.session()) {
            Result result = session.run(query, params);
            while (result.hasNext()) {
                Record record = result.next();
                Map<String, Object> row = new HashMap<>();
                for (String key : record.keys()) {
                    row.put(key, record.get(key).asObject());
                }
                results.add(row);
            }
        } catch (Exception e) {
            log.error("图谱查询失败: {}", e.getMessage());
            throw new RuntimeException("图谱查询失败: " + e.getMessage(), e);
        }
        return results;
    }
}
