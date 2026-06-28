package org.example.smartcustomer.service.analysis.chain.incident;

import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.client.QdrantVectorClient;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.example.smartcustomer.service.InteractiveAnalysisService.EntryPoint;
import org.example.smartcustomer.service.KnowledgeGraphQueryService;
import org.example.smartcustomer.service.SemanticDocIngestService;
import org.example.smartcustomer.service.analysis.UnknownFact;
import org.example.smartcustomer.service.analysis.UnknownFactCollector;
import org.example.smartcustomer.service.analysis.entrypoint.EntryPointCandidateService;
import org.neo4j.driver.*;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 线上问题排查：入口候选搜索服务。
 *
 * 从 InteractiveAnalysisService.findEntryPoints() 旧路径迁移而来，
 * 负责多数据源候选入口搜索：
 *   1. 意图词典匹配 (intent_dict)
 *   2. 语义文档向量检索 (Qdrant)
 *   3. Neo4j Endpoint 关键词搜索
 *   4. 调用链反向追溯
 */
@Slf4j
@Service
public class DiagnosisEntryPointSearchService {

    private final DashScopeClient dashScopeClient;
    private final QdrantVectorClient qdrantClient;
    private final Driver neo4jDriver;
    private final KnowledgeGraphQueryService kgQueryService;
    private final EntryPointCandidateService entryPointCandidateService;
    private final UnknownFactCollector unknownFactCollector;
    private final CodeIndexConfig codeIndexConfig;
    private volatile Map<String, String> javadocCache;

    public DiagnosisEntryPointSearchService(DashScopeClient dashScopeClient,
                                            QdrantVectorClient qdrantClient,
                                            Driver neo4jDriver,
                                            KnowledgeGraphQueryService kgQueryService,
                                            EntryPointCandidateService entryPointCandidateService,
                                            CodeIndexConfig codeIndexConfig) {
        this.dashScopeClient = dashScopeClient;
        this.qdrantClient = qdrantClient;
        this.neo4jDriver = neo4jDriver;
        this.kgQueryService = kgQueryService;
        this.entryPointCandidateService = entryPointCandidateService;
        this.codeIndexConfig = codeIndexConfig;
        this.unknownFactCollector = new UnknownFactCollector(
            new org.example.smartcustomer.service.analysis.DtoFieldResolver(codeIndexConfig));
    }

    /**
     * 多数据源候选入口搜索。
     */
    public List<EntryPoint> search(String question) {
        List<EntryPoint> entryPoints = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();

        // 来源 1: 意图词典匹配
        entryPoints.addAll(entryPointCandidateService.matchIntentEntryPoints(question, seenIds));
        log.info("诊断入口搜索-意图词典匹配: 命中 {} 个候选", entryPoints.size());

        // 来源 2: 语义文档向量检索（只查 Endpoint 类型）
        try {
            List<Float> queryVec = dashScopeClient.embed(question);
            List<SemanticDocIngestService.SemanticDoc> docs = qdrantClient.searchSemanticDocs(queryVec, 10);
            log.info("诊断入口搜索-语义文档检索: 命中 {} 个文档", docs.size());
            for (SemanticDocIngestService.SemanticDoc doc : docs) {
                if (!"Endpoint".equals(doc.getNodeType())) continue;
                String methodLabel = extractMethodLabel(doc.getNodeId());
                if (methodLabel != null && !seenIds.contains(methodLabel)) {
                    seenIds.add(methodLabel);
                    EntryPoint entry = new EntryPoint();
                    entry.setMethodLabel(methodLabel);
                    entry.setEntryPointType("HTTP接口");
                    entry.setSource("语义检索:" + doc.getDocType());
                    String title = doc.getTitle();
                    if (title != null && title.matches("(GET|POST|PUT|DELETE)\\s+.+")) {
                        entry.setEndpoint(title);
                    }
                    enrichTitle(entry, doc);
                    entryPoints.add(entry);
                }
            }
        } catch (Exception e) {
            log.warn("诊断入口搜索-语义文档检索失败: {}", e.getMessage());
        }

        // 来源 3: Endpoint 关键词搜索
        List<Map<String, Object>> endpoints = kgQueryService.findEndpoints(question, 10);
        for (Map<String, Object> ep : endpoints) {
            String handler = (String) ep.get("handler");
            if (handler != null && !seenIds.contains(handler)) {
                seenIds.add(handler);
                EntryPoint entry = new EntryPoint();
                entry.setMethodLabel(handler);
                entry.setEntryPointType("HTTP接口");
                entry.setEndpoint((String) ep.get("endpoint"));
                entry.setSource("Endpoint搜索");
                String jd = getJavadocCache().get(handler);
                if (jd != null) entry.setTitle(jd);
                entryPoints.add(entry);
            }
        }

        // 来源 3b: 如果以上都没命中，从 Neo4j 查全部 Endpoint
        if (entryPoints.isEmpty()) {
            log.info("诊断入口搜索: 未命中具体接口，从 Neo4j 查全部 Endpoint");
            try (Session session = neo4jDriver.session()) {
                Result res = session.run(
                    "MATCH (e:Endpoint)-[:HANDLED_BY]->(m:Method) " +
                    "RETURN e.label AS endpoint, m.label AS handler " +
                    "ORDER BY endpoint LIMIT 50");
                while (res.hasNext()) {
                    Record r = res.next();
                    String handler = r.get("handler").asString();
                    if (!seenIds.contains(handler)) {
                        seenIds.add(handler);
                        EntryPoint entry = new EntryPoint();
                        entry.setMethodLabel(handler);
                        entry.setEntryPointType("HTTP接口");
                        entry.setEndpoint(r.get("endpoint").asString());
                        entry.setSource("全部Endpoint");
                        String jd = getJavadocCache().get(handler);
                        if (jd != null) entry.setTitle(jd);
                        entryPoints.add(entry);
                    }
                }
            } catch (Exception e) {
                log.warn("诊断入口搜索-查全部 Endpoint 失败: {}", e.getMessage());
            }
        }

        // 补充 endpoint（从图谱反查）
        for (EntryPoint entry : entryPoints) {
            if (entry.getEndpoint() == null && "HTTP接口".equals(entry.getEntryPointType())) {
                try {
                    List<Map<String, Object>> eps = kgQueryService.searchNodes(entry.getMethodLabel(), "Endpoint", 1);
                    if (!eps.isEmpty()) {
                        try (Session session = neo4jDriver.session()) {
                            Result res = session.run(
                                "MATCH (e:Endpoint)-[:HANDLED_BY]->(m:Method {label: $label}) RETURN e.label AS ep LIMIT 1",
                                Map.of("label", entry.getMethodLabel()));
                            if (res.hasNext()) {
                                entry.setEndpoint(res.next().get("ep").asString());
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        }

        // 补充 javadoc
        for (EntryPoint entry : entryPoints) {
            if (entry.getTitle() == null) {
                String jd = getJavadocCache().get(entry.getMethodLabel());
                if (jd != null) entry.setTitle(jd);
            }
        }

        // 来源 4: 调用链反向追溯
        Set<String> toTrace = new HashSet<>(seenIds);
        for (String methodLabel : toTrace) {
            List<EntryPoint> traced = traceBackToEntryPoints(methodLabel, 3);
            for (EntryPoint ep : traced) {
                if (!"HTTP接口".equals(ep.getEntryPointType())) continue;
                if (!seenIds.contains(ep.getMethodLabel())) {
                    seenIds.add(ep.getMethodLabel());
                    ep.setSource("调用链追溯");
                    String jd = getJavadocCache().get(ep.getMethodLabel());
                    if (jd != null) ep.setTitle(jd);
                    entryPoints.add(ep);
                }
            }
        }

        return entryPoints;
    }

    /** 汇总候选入口共同涉及的未知事实 */
    public List<UnknownFact> collectSharedUnknownFacts(List<EntryPoint> entryPoints) {
        Map<String, UnknownFact> facts = new LinkedHashMap<>();
        for (EntryPoint entry : entryPoints == null ? List.<EntryPoint>of() : entryPoints) {
            List<UnknownFact> entryFacts = unknownFactCollector.collect(List.of(), entry.getMethodLabel());
            for (UnknownFact fact : entryFacts) {
                facts.putIfAbsent(fact.getFactKey(), fact);
            }
        }
        return new ArrayList<>(facts.values());
    }

    // ==================== 内部方法 ====================

    private void enrichTitle(EntryPoint entry, SemanticDocIngestService.SemanticDoc doc) {
        String methodLabel = entry.getMethodLabel();
        String javadoc = getJavadocCache().get(methodLabel);
        if (javadoc != null && !javadoc.isEmpty()) {
            entry.setTitle(javadoc);
        } else if (doc.getBusinessTerms() != null) {
            List<String> cleanTerms = doc.getBusinessTerms().stream()
                .filter(t -> !t.contains("待人工确认") && !t.contains("业务含义") && t.length() <= 10)
                .limit(3)
                .collect(Collectors.toList());
            if (!cleanTerms.isEmpty()) {
                entry.setTitle(String.join("/", cleanTerms));
            }
        }
    }

    /** 从 nodeId 提取 methodLabel */
    private String extractMethodLabel(String nodeId) {
        if (nodeId == null) return null;
        int hashIdx = nodeId.indexOf('#');
        if (hashIdx < 0) return null;
        int start = nodeId.lastIndexOf('.', hashIdx);
        start = nodeId.lastIndexOf(' ', start);
        start = start < 0 ? 0 : start + 1;
        String candidate = nodeId.substring(start);
        int classStart = candidate.indexOf("com.");
        if (classStart > 0) candidate = candidate.substring(classStart);
        int parenEnd = candidate.lastIndexOf(')');
        if (parenEnd > 0) candidate = candidate.substring(0, parenEnd + 1);
        return candidate.contains("#") ? candidate : null;
    }

    /** 反向追溯入口方法 */
    private List<EntryPoint> traceBackToEntryPoints(String methodKey, int maxDepth) {
        List<EntryPoint> result = new ArrayList<>();
        try {
            List<Map<String, Object>> methodNodes = kgQueryService.searchNodes(methodKey, "Method", 1);
            if (methodNodes.isEmpty()) return result;
            String methodLabel = (String) methodNodes.get(0).get("label");

            try (Session session = neo4jDriver.session()) {
                String cypher = String.format(
                    "MATCH path = (entry:Method)-[:CALLS*0..%d]->(target:Method {label: $label}) " +
                    "WHERE NOT ()-[:CALLS]->(entry) " +
                    "RETURN DISTINCT entry.label AS entryLabel, " +
                    "       length(path) AS hops, " +
                    "       [n IN nodes(path) | n.label] AS chain " +
                    "ORDER BY hops ASC " +
                    "LIMIT 10", maxDepth);

                Result res = session.run(cypher, Map.of("label", methodLabel));
                while (res.hasNext()) {
                    Record r = res.next();
                    EntryPoint ep = new EntryPoint();
                    ep.setMethodLabel(r.get("entryLabel").asString());
                    ep.setHops(r.get("hops").asInt());
                    List<String> chain = new ArrayList<>();
                    for (Value v : r.get("chain").values()) {
                        chain.add(v.asString());
                    }
                    ep.setCallChain(chain);
                    if (isEndpointHandler(ep.getMethodLabel())) {
                        ep.setEntryPointType("HTTP接口");
                    } else {
                        ep.setEntryPointType("入口方法");
                    }
                    result.add(ep);
                }
            }
        } catch (Exception e) {
            log.warn("诊断入口搜索-追溯入口方法失败 {}: {}", methodKey, e.getMessage());
        }
        return result;
    }

    /** 判断一个方法是否是 Endpoint handler */
    private boolean isEndpointHandler(String methodLabel) {
        try (Session session = neo4jDriver.session()) {
            Result res = session.run(
                "MATCH (e:Endpoint)-[:HANDLED_BY]->(m:Method {label: $label}) RETURN e.label AS ep LIMIT 1",
                Map.of("label", methodLabel));
            return res.hasNext();
        } catch (Exception e) {
            return false;
        }
    }

    /** 从 intent_seed.json 加载 methodLabel → javadoc 映射 */
    private Map<String, String> getJavadocCache() {
        if (javadocCache != null) return javadocCache;
        synchronized (this) {
            if (javadocCache != null) return javadocCache;
            javadocCache = new HashMap<>();
            try {
                java.io.File file = new java.io.File(codeIndexConfig.getCodeIndexPath()
                    .replace("code_index.json", "intent_seed.json"));
                if (!file.exists()) return javadocCache;
                com.fasterxml.jackson.databind.JsonNode root =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(file);
                for (com.fasterxml.jackson.databind.JsonNode entry : root.path("entries")) {
                    String methodLabel = entry.path("methodLabel").asText("");
                    String javadoc = entry.path("javadoc").asText("");
                    if (!methodLabel.isEmpty() && !javadoc.isEmpty()
                        && !javadoc.contains("待人工确认")) {
                        javadocCache.put(methodLabel, javadoc.trim());
                    }
                }
                log.info("诊断入口搜索-加载 intent_seed javadoc: {} 条", javadocCache.size());
            } catch (Exception e) {
                log.warn("诊断入口搜索-加载 intent_seed 失败: {}", e.getMessage());
            }
            return javadocCache;
        }
    }
}
