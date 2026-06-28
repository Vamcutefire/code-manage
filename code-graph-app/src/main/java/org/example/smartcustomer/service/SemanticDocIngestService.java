package org.example.smartcustomer.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.client.QdrantVectorClient;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 语义文档导入服务。
 *
 * 输入：IDEA 插件工具链生成的 semantic_documents.json
 *       （比 code_index.json 的 sourceSnippet 更适合向量检索，包含 businessTerms/questionExamples/intentTags）
 *
 * 流程：解析 JSON → 按 searchText 字段向量化 → 存入 Qdrant
 *
 * 每个 semantic document 对应一个 Qdrant point，payload 包含：
 *   docId / nodeId / nodeType / docType / title / intentTags / riskSignals
 *
 * 同时把 searchText 存入 payload，便于 LLM 引用。
 */
@Slf4j
@Service
public class SemanticDocIngestService {

    private static final int EMBED_BATCH = 10;

    private final CodeIndexConfig config;
    private final DashScopeClient dashScopeClient;
    private final QdrantVectorClient qdrantClient;
    private final ObjectMapper mapper = new ObjectMapper();

    public SemanticDocIngestService(CodeIndexConfig config,
                                     DashScopeClient dashScopeClient,
                                     QdrantVectorClient qdrantClient) {
        this.config = config;
        this.dashScopeClient = dashScopeClient;
        this.qdrantClient = qdrantClient;
    }

    /**
     * 全量导入语义文档。返回导入的文档数。
     * @param rebuild 是否先清空集合
     */
    public int ingestAll(boolean rebuild) {
        File file = new File(config.getSemanticDocumentsPath());
        if (!file.exists()) {
            throw new IllegalStateException("semantic_documents.json 不存在: " + file.getAbsolutePath());
        }

        log.info("开始解析 semantic_documents.json: {}", file.getAbsolutePath());
        List<SemanticDoc> docs = parseSemanticDocuments(file);
        log.info("解析完成，共 {} 个语义文档", docs.size());

        if (rebuild) {
            qdrantClient.deleteCollection();
        }
        qdrantClient.ensureCollection();

        int total = 0;
        int skipped = 0;
        for (int i = 0; i < docs.size(); i += EMBED_BATCH) {
            int end = Math.min(i + EMBED_BATCH, docs.size());
            List<SemanticDoc> batch = docs.subList(i, end);
            List<String> texts = batch.stream()
                .map(SemanticDoc::getSearchText)
                .collect(Collectors.toList());
            try {
                List<List<Float>> vectors = dashScopeClient.embed(texts);
                qdrantClient.upsertSemanticDocs(batch, vectors);
                total += batch.size();
            } catch (Exception e) {
                log.warn("批量 embedding 失败，降级为逐条处理: {}", e.getMessage());
                for (int j = 0; j < batch.size(); j++) {
                    try {
                        List<List<Float>> single = dashScopeClient.embed(List.of(texts.get(j)));
                        qdrantClient.upsertSemanticDocs(List.of(batch.get(j)), single);
                        total++;
                    } catch (Exception singleEx) {
                        skipped++;
                        log.warn("跳过文档 {}: {}", batch.get(j).getDocId(),
                            singleEx.getMessage().length() > 100
                                ? singleEx.getMessage().substring(0, 100)
                                : singleEx.getMessage());
                    }
                }
            }
            if (total % 100 < EMBED_BATCH) {
                log.info("已导入 {}/{} (跳过 {})", total, docs.size(), skipped);
            }
        }
        log.info("全量导入完成，共 {} 个文档，跳过 {}", total, skipped);
        return total;
    }

    /** 解析 semantic_documents.json */
    List<SemanticDoc> parseSemanticDocuments(File file) {
        List<SemanticDoc> result = new ArrayList<>();
        try {
            JsonNode root = mapper.readTree(file);
            JsonNode documents = root.path("documents");
            for (JsonNode docNode : documents) {
                SemanticDoc doc = new SemanticDoc();
                doc.setDocId(docNode.path("docId").asText(""));
                doc.setNodeId(docNode.path("nodeId").asText(""));
                doc.setNodeType(docNode.path("nodeType").asText(""));
                doc.setDocType(docNode.path("docType").asText(""));
                doc.setTitle(docNode.path("title").asText(""));
                doc.setSearchText(docNode.path("searchText").asText(""));
                doc.setConfidence(docNode.path("confidence").asDouble(0.5));

                // 数组字段
                doc.setExactTerms(toStringList(docNode.path("exactTerms")));
                doc.setBusinessTerms(toStringList(docNode.path("businessTerms")));
                doc.setTechnicalTerms(toStringList(docNode.path("technicalTerms")));
                doc.setRelationTerms(toStringList(docNode.path("relationTerms")));
                doc.setIntentTags(toStringList(docNode.path("intentTags")));
                doc.setRiskSignals(toStringList(docNode.path("riskSignals")));
                doc.setQuestionExamples(toStringList(docNode.path("questionExamples")));
                doc.setEvidenceRefs(toStringList(docNode.path("evidenceRefs")));

                // 截断 searchText 避免超过 embedding 模型的 token 限制
                String searchText = doc.getSearchText();
                if (searchText.length() > config.getMaxChunkSize()) {
                    doc.setSearchText(searchText.substring(0, config.getMaxChunkSize()));
                }

                if (!doc.getDocId().isEmpty() && !doc.getSearchText().isEmpty()) {
                    result.add(doc);
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("解析 semantic_documents.json 失败: " + e.getMessage(), e);
        }
        return result;
    }

    private List<String> toStringList(JsonNode node) {
        List<String> result = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode n : node) {
                result.add(n.asText(""));
            }
        }
        return result;
    }

    // ---------- 数据结构 ----------

    @Data
    public static class SemanticDoc {
        private String docId;
        private String nodeId;
        private String nodeType;      // Endpoint / Method / ConfigKey / Table / ...
        private String docType;       // identity-doc / flow-doc / risk-doc / ...
        private String title;
        private String searchText;    // 用于向量化的文本
        private List<String> exactTerms;
        private List<String> businessTerms;
        private List<String> technicalTerms;
        private List<String> relationTerms;
        private List<String> intentTags;
        private List<String> riskSignals;
        private List<String> questionExamples;
        private List<String> evidenceRefs;
        private double confidence;
    }
}
