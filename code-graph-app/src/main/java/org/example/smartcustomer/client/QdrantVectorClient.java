package org.example.smartcustomer.client;

import io.qdrant.client.PointIdFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.ValueFactory;
import io.qdrant.client.VectorsFactory;
import io.qdrant.client.WithPayloadSelectorFactory;
import io.qdrant.client.grpc.Collections;
import io.qdrant.client.grpc.JsonWithInt;
import io.qdrant.client.grpc.Points;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.config.QdrantConfig;
import org.example.smartcustomer.dto.CodeChunk;
import org.example.smartcustomer.service.analysis.understanding.QuestionMemoryRecord;
import org.example.smartcustomer.service.SemanticDocIngestService.SemanticDoc;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Qdrant 向量库封装客户端。
 * 提供集合管理、批量插入、语义检索能力。
 */
@Slf4j
@Component
public class QdrantVectorClient {

    private final QdrantClient qdrantClient;
    private final QdrantConfig qdrantConfig;

    public QdrantVectorClient(QdrantClient qdrantClient, QdrantConfig qdrantConfig) {
        this.qdrantClient = qdrantClient;
        this.qdrantConfig = qdrantConfig;
    }

    /** 创建集合（若不存在）。向量维度默认 1536，余弦距离。 */
    public void ensureCollection() {
        String name = qdrantConfig.getCollectionName();
        ensureCollection(name);
    }

    public void ensureQuestionMemoryCollection() {
        ensureCollection(qdrantConfig.getQuestionMemoryCollectionName());
    }

    private void ensureCollection(String name) {
        try {
            List<String> collections = qdrantClient.listCollectionsAsync().get(10, TimeUnit.SECONDS);
            if (collections.contains(name)) {
                log.info("Qdrant 集合已存在: {}", name);
                return;
            }
            Collections.VectorParams vectorParams = Collections.VectorParams.newBuilder()
                .setSize(qdrantConfig.getVectorSize())
                .setDistance(Collections.Distance.Cosine)
                .build();
            qdrantClient.createCollectionAsync(name, vectorParams).get(30, TimeUnit.SECONDS);
            log.info("Qdrant 集合创建成功: {}, 维度={}", name, qdrantConfig.getVectorSize());
        } catch (Exception e) {
            log.error("创建 Qdrant 集合失败: {}", e.getMessage());
            throw new RuntimeException("创建集合失败", e);
        }
    }

    /** 删除集合（重建索引用） */
    public void deleteCollection() {
        try {
            qdrantClient.deleteCollectionAsync(qdrantConfig.getCollectionName())
                .get(30, TimeUnit.SECONDS);
            log.info("已删除集合: {}", qdrantConfig.getCollectionName());
        } catch (Exception e) {
            log.warn("删除集合失败（可能不存在）: {}", e.getMessage());
        }
    }

    /** 集合当前点数 */
    public long countPoints() {
        try {
            return qdrantClient.countAsync(qdrantConfig.getCollectionName())
                .get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("count 失败: {}", e.getMessage());
            return -1L;
        }
    }

    /**
     * 批量插入代码 chunks。
     * 使用稳定 hash 作为 point id，便于幂等更新。
     */
    public void upsertChunks(List<CodeChunk> chunks, List<List<Float>> vectors) {
        if (chunks.size() != vectors.size()) {
            throw new IllegalArgumentException("chunks 与 vectors 数量不一致");
        }
        String collection = qdrantConfig.getCollectionName();
        List<Points.PointStruct> points = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            CodeChunk c = chunks.get(i);
            List<Float> vec = vectors.get(i);
            Points.PointStruct.Builder pb = Points.PointStruct.newBuilder()
                .setId(PointIdFactory.id(hashId(c.getId())))
                .setVectors(VectorsFactory.vectors(vec));

            Map<String, JsonWithInt.Value> payload = new HashMap<>();
            payload.put("className", ValueFactory.value(c.getClassName()));
            payload.put("methodName", ValueFactory.value(c.getMethodName()));
            payload.put("signature", ValueFactory.value(c.getSignature()));
            payload.put("filePath", ValueFactory.value(c.getFilePath()));
            payload.put("startLine", ValueFactory.value((long) c.getStartLine()));
            payload.put("endLine", ValueFactory.value((long) c.getEndLine()));
            payload.put("calls", ValueFactory.value(c.getCalls() == null ? "" : c.getCalls()));
            payload.put("annotations", ValueFactory.value(c.getAnnotations() == null ? "" : c.getAnnotations()));
            payload.put("chunkText", ValueFactory.value(c.getChunkText()));
            payload.put("sourceSnippet", ValueFactory.value(c.getSourceSnippet() == null ? "" : c.getSourceSnippet()));
            pb.putAllPayload(payload);
            points.add(pb.build());
        }

        try {
            qdrantClient.upsertAsync(collection, points).get(60, TimeUnit.SECONDS);
            log.info("成功插入 {} 个点到 {}", points.size(), collection);
        } catch (Exception e) {
            log.error("批量插入失败: {}", e.getMessage());
            throw new RuntimeException("批量插入失败", e);
        }
    }

    /**
     * 语义检索 topK 代码 chunks。
     */
    public List<CodeChunk> search(List<Float> queryVector, int topK) {
        String collection = qdrantConfig.getCollectionName();
        try {
            Points.SearchPoints searchRequest = Points.SearchPoints.newBuilder()
                .setCollectionName(collection)
                .addAllVector(queryVector)
                .setLimit(topK)
                .setWithPayload(WithPayloadSelectorFactory.enable(true))
                .build();

            List<Points.ScoredPoint> scored = qdrantClient.searchAsync(searchRequest)
                .get(30, TimeUnit.SECONDS);

            List<CodeChunk> result = new ArrayList<>();
            for (Points.ScoredPoint sp : scored) {
                CodeChunk chunk = new CodeChunk();
                Map<String, JsonWithInt.Value> payload = sp.getPayloadMap();
                chunk.setClassName(getStr(payload, "className"));
                chunk.setMethodName(getStr(payload, "methodName"));
                chunk.setSignature(getStr(payload, "signature"));
                chunk.setFilePath(getStr(payload, "filePath"));
                chunk.setStartLine((int) getLong(payload, "startLine"));
                chunk.setEndLine((int) getLong(payload, "endLine"));
                chunk.setCalls(getStr(payload, "calls"));
                chunk.setAnnotations(getStr(payload, "annotations"));
                chunk.setChunkText(getStr(payload, "chunkText"));
                chunk.setSourceSnippet(getStr(payload, "sourceSnippet"));
                chunk.setScore(sp.getScore());
                result.add(chunk);
            }
            return result;
        } catch (Exception e) {
            log.error("检索失败: {}", e.getMessage());
            throw new RuntimeException("检索失败", e);
        }
    }

    // ---------- 语义文档 ----------

    /**
     * 批量插入语义文档。
     */
    public void upsertSemanticDocs(List<SemanticDoc> docs, List<List<Float>> vectors) {
        if (docs.size() != vectors.size()) {
            throw new IllegalArgumentException("docs 与 vectors 数量不一致");
        }
        String collection = qdrantConfig.getCollectionName();
        List<Points.PointStruct> points = new ArrayList<>();
        for (int i = 0; i < docs.size(); i++) {
            SemanticDoc doc = docs.get(i);
            List<Float> vec = vectors.get(i);
            Points.PointStruct.Builder pb = Points.PointStruct.newBuilder()
                .setId(PointIdFactory.id(hashId(doc.getDocId())))
                .setVectors(VectorsFactory.vectors(vec));

            Map<String, JsonWithInt.Value> payload = new HashMap<>();
            payload.put("docId", ValueFactory.value(doc.getDocId()));
            payload.put("nodeId", ValueFactory.value(doc.getNodeId()));
            payload.put("nodeType", ValueFactory.value(doc.getNodeType()));
            payload.put("docType", ValueFactory.value(doc.getDocType()));
            payload.put("title", ValueFactory.value(doc.getTitle()));
            payload.put("searchText", ValueFactory.value(doc.getSearchText()));
            payload.put("confidence", ValueFactory.value((long) (doc.getConfidence() * 100)));
            // intentTags / riskSignals 用逗号拼接（Qdrant payload 不支持数组）
            payload.put("intentTags", ValueFactory.value(String.join(",", doc.getIntentTags())));
            payload.put("riskSignals", ValueFactory.value(String.join(",", doc.getRiskSignals())));
            payload.put("businessTerms", ValueFactory.value(String.join(",", doc.getBusinessTerms())));
            payload.put("questionExamples", ValueFactory.value(String.join("\n", doc.getQuestionExamples())));
            payload.put("systemCode", ValueFactory.value("ats-avd"));
            pb.putAllPayload(payload);
            points.add(pb.build());
        }

        try {
            qdrantClient.upsertAsync(collection, points).get(60, TimeUnit.SECONDS);
            log.info("成功插入 {} 个语义文档到 {}", points.size(), collection);
        } catch (Exception e) {
            log.error("批量插入语义文档失败: {}", e.getMessage());
            throw new RuntimeException("批量插入失败", e);
        }
    }

    /**
     * 语义文档检索。返回命中的语义文档列表。
     */
    public List<SemanticDoc> searchSemanticDocs(List<Float> queryVector, int topK) {
        String collection = qdrantConfig.getCollectionName();
        try {
            Points.SearchPoints searchRequest = Points.SearchPoints.newBuilder()
                .setCollectionName(collection)
                .addAllVector(queryVector)
                .setLimit(topK)
                .setWithPayload(WithPayloadSelectorFactory.enable(true))
                .build();

            List<Points.ScoredPoint> scored = qdrantClient.searchAsync(searchRequest)
                .get(30, TimeUnit.SECONDS);

            List<SemanticDoc> result = new ArrayList<>();
            for (Points.ScoredPoint sp : scored) {
                Map<String, JsonWithInt.Value> payload = sp.getPayloadMap();
                SemanticDoc doc = new SemanticDoc();
                doc.setDocId(getStr(payload, "docId"));
                doc.setNodeId(getStr(payload, "nodeId"));
                doc.setNodeType(getStr(payload, "nodeType"));
                doc.setDocType(getStr(payload, "docType"));
                doc.setTitle(getStr(payload, "title"));
                doc.setSearchText(getStr(payload, "searchText"));
                doc.setIntentTags(splitCsv(getStr(payload, "intentTags")));
                doc.setRiskSignals(splitCsv(getStr(payload, "riskSignals")));
                doc.setBusinessTerms(splitCsv(getStr(payload, "businessTerms")));
                doc.setQuestionExamples(splitLines(getStr(payload, "questionExamples")));
                doc.setConfidence(getLong(payload, "confidence") / 100.0);
                result.add(doc);
            }
            return result;
        } catch (Exception e) {
            log.error("语义文档检索失败: {}", e.getMessage());
            throw new RuntimeException("检索失败", e);
        }
    }

    public void upsertQuestionMemory(QuestionMemoryRecord record, List<Float> vector, String routeJson) {
        String collection = qdrantConfig.getQuestionMemoryCollectionName();
        try {
            ensureQuestionMemoryCollection();
            Points.PointStruct.Builder pb = Points.PointStruct.newBuilder()
                .setId(PointIdFactory.id(hashId(record.getId())))
                .setVectors(VectorsFactory.vectors(vector));
            Map<String, JsonWithInt.Value> payload = new HashMap<>();
            payload.put("id", ValueFactory.value(record.getId()));
            payload.put("rawQuestion", ValueFactory.value(record.getRawQuestion()));
            payload.put("normalizedQuestion", ValueFactory.value(record.getNormalizedQuestion()));
            payload.put("routeJson", ValueFactory.value(routeJson == null ? "" : routeJson));
            payload.put("hitCount", ValueFactory.value((long) record.getHitCount()));
            payload.put("createdAt", ValueFactory.value(record.getCreatedAt()));
            payload.put("lastHitAt", ValueFactory.value(record.getLastHitAt()));
            payload.put("lastVerifiedAt", ValueFactory.value(record.getLastVerifiedAt()));
            payload.put("status", ValueFactory.value(record.getStatus()));
            payload.put("driftMessage", ValueFactory.value(record.getDriftMessage()));
            pb.putAllPayload(payload);
            qdrantClient.upsertAsync(collection, List.of(pb.build())).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("写入问题理解记忆失败: {}", e.getMessage());
        }
    }

    public List<QuestionMemoryRecord> searchQuestionMemory(List<Float> queryVector, int topK) {
        String collection = qdrantConfig.getQuestionMemoryCollectionName();
        try {
            ensureQuestionMemoryCollection();
            Points.SearchPoints searchRequest = Points.SearchPoints.newBuilder()
                .setCollectionName(collection)
                .addAllVector(queryVector)
                .setLimit(topK)
                .setWithPayload(WithPayloadSelectorFactory.enable(true))
                .build();
            List<Points.ScoredPoint> scored = qdrantClient.searchAsync(searchRequest)
                .get(30, TimeUnit.SECONDS);
            List<QuestionMemoryRecord> result = new ArrayList<>();
            for (Points.ScoredPoint sp : scored) {
                Map<String, JsonWithInt.Value> payload = sp.getPayloadMap();
                QuestionMemoryRecord record = new QuestionMemoryRecord();
                record.setId(getStr(payload, "id"));
                record.setRawQuestion(getStr(payload, "rawQuestion"));
                record.setNormalizedQuestion(getStr(payload, "normalizedQuestion"));
                record.setSimilarity(sp.getScore());
                record.setHitCount((int) getLong(payload, "hitCount"));
                record.setCreatedAt(getLong(payload, "createdAt"));
                record.setLastHitAt(getLong(payload, "lastHitAt"));
                record.setLastVerifiedAt(getLong(payload, "lastVerifiedAt"));
                record.setStatus(getStr(payload, "status"));
                record.setDriftMessage(getStr(payload, "driftMessage"));
                record.setRouteJson(getStr(payload, "routeJson"));
                result.add(record);
            }
            return result;
        } catch (Exception e) {
            log.warn("检索问题理解记忆失败: {}", e.getMessage());
            return List.of();
        }
    }

    private static List<String> splitCsv(String s) {
        if (s == null || s.isEmpty()) return new ArrayList<>();
        List<String> result = new ArrayList<>();
        for (String part : s.split(",")) {
            if (!part.trim().isEmpty()) result.add(part.trim());
        }
        return result;
    }

    private static List<String> splitLines(String s) {
        if (s == null || s.isEmpty()) return new ArrayList<>();
        List<String> result = new ArrayList<>();
        for (String part : s.split("\n")) {
            if (!part.trim().isEmpty()) result.add(part.trim());
        }
        return result;
    }

    // ---------- helpers ----------

    private static long hashId(String key) {
        if (key == null) return 0L;
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < key.length(); i++) {
            h ^= key.charAt(i);
            h *= 0x100000001b3L;
        }
        return h & 0x7FFFFFFFFFFFFFFFL;
    }

    private static String getStr(Map<String, JsonWithInt.Value> payload, String key) {
        JsonWithInt.Value v = payload.get(key);
        if (v == null) return "";
        return v.hasStringValue() ? v.getStringValue() : v.toString();
    }

    private static long getLong(Map<String, JsonWithInt.Value> payload, String key) {
        JsonWithInt.Value v = payload.get(key);
        if (v == null) return 0L;
        return v.hasIntegerValue() ? v.getIntegerValue() : 0L;
    }
}
