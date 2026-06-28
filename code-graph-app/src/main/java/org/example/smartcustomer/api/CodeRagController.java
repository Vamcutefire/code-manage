package org.example.smartcustomer.api;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.QdrantVectorClient;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.example.smartcustomer.dto.CodeChunk;
import org.example.smartcustomer.entity.SystemImportFile;
import org.example.smartcustomer.repository.SystemImportFileRepository;
import org.example.smartcustomer.service.CodeRagService;
import org.example.smartcustomer.service.CodeStructureIngestService;
import org.example.smartcustomer.service.SemanticDocIngestService;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 代码 RAG 管理 + 问答接口。
 *
 *  - POST /api/code-rag/ingest          全量导入 code_index.json 到 Qdrant
 *  - GET  /api/code-rag/count           查询集合点数
 *  - POST /api/code-rag/retrieve        仅检索（不调 LLM）
 *  - POST /api/code-rag/ask             RAG 问答
 */
@Slf4j
@RestController
@RequestMapping("/api/code-rag")
public class CodeRagController {

    private final CodeStructureIngestService ingestService;
    private final CodeRagService codeRagService;
    private final QdrantVectorClient qdrantVectorClient;
    private final SemanticDocIngestService semanticIngestService;
    private final CodeIndexConfig codeIndexConfig;
    private final SystemImportFileRepository importFileRepository;

    public CodeRagController(CodeStructureIngestService ingestService,
                              CodeRagService codeRagService,
                              QdrantVectorClient qdrantVectorClient,
                              SemanticDocIngestService semanticIngestService,
                              CodeIndexConfig codeIndexConfig,
                              SystemImportFileRepository importFileRepository) {
        this.ingestService = ingestService;
        this.codeRagService = codeRagService;
        this.qdrantVectorClient = qdrantVectorClient;
        this.semanticIngestService = semanticIngestService;
        this.codeIndexConfig = codeIndexConfig;
        this.importFileRepository = importFileRepository;
    }

    @Data
    public static class IngestRequest {
        /** 是否先清空集合再重建 */
        private boolean rebuild = true;
    }

    @Data
    public static class RetrieveRequest {
        private String question;
        private int topK = 5;
    }

    @PostMapping("/ingest")
    public Map<String, Object> ingest(@RequestBody(required = false) IngestRequest req) {
        boolean rebuild = req == null || req.isRebuild();
        log.info("触发代码索引导入, rebuild={}", rebuild);
        int count = ingestService.ingestAll(rebuild);
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("ingestedCount", count);
        return resp;
    }

    /**
     * 全量导入语义文档 (semantic_documents.json) 到 Qdrant。
     */
    @PostMapping("/ingest-semantic")
    public Map<String, Object> ingestSemantic(@RequestBody(required = false) IngestRequest req) {
        boolean rebuild = req == null || req.isRebuild();
        log.info("触发语义文档导入, rebuild={}", rebuild);
        int count = semanticIngestService.ingestAll(rebuild);
        markSemanticDocumentsImported();
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("ingestedCount", count);
        return resp;
    }

    private void markSemanticDocumentsImported() {
        String filePath = codeIndexConfig.getSemanticDocumentsPath();
        if (filePath == null || filePath.isBlank()) {
            return;
        }
        List<SystemImportFile> files = importFileRepository.findByFileTypeAndFilePath("semantic_documents", filePath);
        Timestamp now = new Timestamp(System.currentTimeMillis());
        for (SystemImportFile file : files) {
            file.setImportStatus("imported");
            file.setImportedAt(now);
            file.setUpdatedAt(now);
        }
        if (!files.isEmpty()) {
            importFileRepository.saveAll(files);
        }
    }

    @GetMapping("/count")
    public Map<String, Object> count() {
        Map<String, Object> resp = new HashMap<>();
        resp.put("collection", "code_elements");
        resp.put("count", qdrantVectorClient.countPoints());
        return resp;
    }

    @PostMapping("/retrieve")
    public List<CodeChunk> retrieve(@RequestBody RetrieveRequest req) {
        return codeRagService.retrieve(req.getQuestion(), req.getTopK());
    }

    @PostMapping("/ask")
    public Map<String, Object> ask(@RequestBody RetrieveRequest req) {
        String answer = codeRagService.ask(req.getQuestion(), req.getTopK());
        List<CodeChunk> refs = codeRagService.retrieve(req.getQuestion(), req.getTopK());
        Map<String, Object> resp = new HashMap<>();
        resp.put("answer", answer);
        resp.put("references", refs);
        return resp;
    }
}
