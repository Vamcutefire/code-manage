package org.example.smartcustomer.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.client.QdrantVectorClient;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.example.smartcustomer.dto.CodeChunk;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 代码结构化数据导入服务。
 *
 * 输入：IDEA 插件导出的 code_index.json
 * 流程：解析 JSON → 按"方法粒度"切 chunk → 批量 embedding → 存 Qdrant
 *
 * 每个 chunk 文本模板：
 *   类: {className}
 *   文件: {filePath}:{startLine}-{endLine}
 *   方法: {signature}
 *   调用: {calls}
 *   源码:
 *   {sourceSnippet}
 */
@Slf4j
@Service
public class CodeStructureIngestService {

    /** 单次 embedding 批量上限（降低单次响应体大小，避免缓冲区溢出） */
    private static final int EMBED_BATCH = 10;

    private final CodeIndexConfig config;
    private final DashScopeClient dashScopeClient;
    private final QdrantVectorClient qdrantClient;
    private final ObjectMapper mapper = new ObjectMapper();

    public CodeStructureIngestService(CodeIndexConfig config,
                                       DashScopeClient dashScopeClient,
                                       QdrantVectorClient qdrantClient) {
        this.config = config;
        this.dashScopeClient = dashScopeClient;
        this.qdrantClient = qdrantClient;
    }

    /**
     * 全量导入。返回导入的 chunk 数。
     * @param rebuild 是否先清空集合
     */
    public int ingestAll(boolean rebuild) {
        File file = new File(config.getCodeIndexPath());
        if (!file.exists()) {
            throw new IllegalStateException("code_index.json 不存在: " + file.getAbsolutePath());
        }

        log.info("开始解析 code_index.json: {}", file.getAbsolutePath());
        List<CodeChunk> chunks = parseCodeIndex(file);
        log.info("解析完成，共 {} 个方法 chunk", chunks.size());

        if (rebuild) {
            qdrantClient.deleteCollection();
        }
        qdrantClient.ensureCollection();

        int total = 0;
        int skipped = 0;
        for (int i = 0; i < chunks.size(); i += EMBED_BATCH) {
            int end = Math.min(i + EMBED_BATCH, chunks.size());
            List<CodeChunk> batch = chunks.subList(i, end);
            List<String> texts = batch.stream().map(CodeChunk::getChunkText)
                .collect(Collectors.toList());
            try {
                List<List<Float>> vectors = dashScopeClient.embed(texts);
                qdrantClient.upsertChunks(batch, vectors);
                total += batch.size();
            } catch (Exception e) {
                log.warn("批量 embedding 失败，降级为逐条处理: {}", e.getMessage());
                // 逐条处理，跳过超长/异常文本
                for (int j = 0; j < batch.size(); j++) {
                    try {
                        List<List<Float>> single = dashScopeClient.embed(List.of(texts.get(j)));
                        qdrantClient.upsertChunks(List.of(batch.get(j)), single);
                        total++;
                    } catch (Exception singleEx) {
                        skipped++;
                        log.warn("跳过 chunk ({}): {}", batch.get(j).getId(),
                            singleEx.getMessage().length() > 100
                                ? singleEx.getMessage().substring(0, 100)
                                : singleEx.getMessage());
                    }
                }
            }
            log.info("已导入 {}/{} (跳过 {})", total, chunks.size(), skipped);
        }
        log.info("全量导入完成，共 {} 个 chunk，跳过 {}", total, skipped);
        return total;
    }

    /** 解析 code_index.json，按方法切 chunk */
    List<CodeChunk> parseCodeIndex(File file) {
        List<CodeChunk> result = new ArrayList<>();
        try {
            JsonNode root = mapper.readTree(file);
            JsonNode files = root.path("files");
            for (JsonNode fNode : files) {
                String filePath = fNode.path("path").asText("");
                String packageName = fNode.path("packageName").asText("");
                JsonNode classes = fNode.path("classes");
                for (JsonNode cNode : classes) {
                    String className = cNode.path("name").asText("");
                    String qualifiedName = cNode.path("qualifiedName").asText(className);
                    JsonNode methods = cNode.path("methods");
                    for (JsonNode mNode : methods) {
                        CodeChunk chunk = buildChunk(filePath, packageName,
                            className, qualifiedName, mNode);
                        if (chunk != null) {
                            result.add(chunk);
                        }
                    }
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("解析 code_index.json 失败: " + e.getMessage(), e);
        }
        return result;
    }

    private CodeChunk buildChunk(String filePath, String packageName,
                                  String className, String qualifiedName,
                                  JsonNode mNode) {
        String methodName = mNode.path("name").asText("");
        if (methodName.isEmpty()) return null;

        String signature = mNode.path("signature").asText(methodName + "()");
        String returnType = mNode.path("returnType").asText("");
        int startLine = mNode.path("startLine").asInt(0);
        int endLine = mNode.path("endLine").asInt(0);
        String sourceSnippet = mNode.path("sourceSnippet").asText("");

        // 调用列表 — exporter 产出的字段是 targetMethod / methodName（不是 target / name）
        StringBuilder calls = new StringBuilder();
        JsonNode callsNode = mNode.path("calls");
        if (callsNode.isArray()) {
            for (JsonNode c : callsNode) {
                // 优先取 targetMethod（PSI resolve 成功的方法 ID），其次 methodName
                String target = c.has("targetMethod") && !c.get("targetMethod").asText("").isEmpty()
                    ? c.get("targetMethod").asText("")
                    : c.has("methodName") ? c.get("methodName").asText("")
                    : c.has("target") ? c.get("target").asText("")       // 兼容旧格式
                    : c.has("name") ? c.get("name").asText("")           // 兼容旧格式
                    : c.asText("");
                if (!target.isEmpty()) {
                    if (calls.length() > 0) calls.append(", ");
                    calls.append(target);
                }
            }
        }

        // 注解
        StringBuilder annotations = new StringBuilder();
        JsonNode annNode = mNode.path("annotations");
        if (annNode.isArray()) {
            for (JsonNode a : annNode) {
                String name = a.has("name") ? a.get("name").asText("")
                    : a.has("qualifiedName") ? a.get("qualifiedName").asText("") : a.asText("");
                if (!name.isEmpty()) {
                    if (annotations.length() > 0) annotations.append(", ");
                    annotations.append(name);
                }
            }
        }

        // 截断超长 sourceSnippet
        String snippet = sourceSnippet;
        if (snippet.length() > config.getMaxChunkSize()) {
            snippet = snippet.substring(0, config.getMaxChunkSize()) + "...";
        }

        // 构造 chunkText（用于向量化的文本）
        StringBuilder text = new StringBuilder();
        text.append("类: ").append(className)
            .append(" (").append(qualifiedName).append(")\n");
        text.append("包: ").append(packageName).append("\n");
        text.append("文件: ").append(filePath).append(":")
            .append(startLine).append("-").append(endLine).append("\n");
        text.append("方法: ").append(signature).append("\n");
        if (!returnType.isEmpty()) {
            text.append("返回类型: ").append(returnType).append("\n");
        }
        if (annotations.length() > 0) {
            text.append("注解: ").append(annotations).append("\n");
        }
        if (calls.length() > 0) {
            text.append("调用: ").append(calls).append("\n");
        }
        text.append("源码:\n").append(snippet);

        CodeChunk chunk = new CodeChunk();
        chunk.setId(qualifiedName + "#" + methodName + "#" + startLine);
        chunk.setClassName(qualifiedName);
        chunk.setMethodName(methodName);
        chunk.setSignature(signature);
        chunk.setFilePath(filePath);
        chunk.setStartLine(startLine);
        chunk.setEndLine(endLine);
        chunk.setCalls(calls.toString());
        chunk.setAnnotations(annotations.toString());
        chunk.setSourceSnippet(sourceSnippet);
        chunk.setChunkText(text.toString());
        return chunk;
    }
}
