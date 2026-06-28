package org.example.smartcustomer.service;

import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.client.QdrantVectorClient;
import org.example.smartcustomer.dto.CodeChunk;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 代码 RAG 服务：用户问题 → embedding → Qdrant 检索 → 拼 prompt → LLM 生成。
 */
@Slf4j
@Service
public class CodeRagService {

    private static final int DEFAULT_TOP_K = 5;
    private static final int MAX_CONTEXT_CHARS = 6000;

    private final DashScopeClient dashScopeClient;
    private final QdrantVectorClient qdrantClient;

    public CodeRagService(DashScopeClient dashScopeClient,
                          QdrantVectorClient qdrantClient) {
        this.dashScopeClient = dashScopeClient;
        this.qdrantClient = qdrantClient;
    }

    /**
     * 代码 RAG 问答（同步）。
     */
    public String ask(String question) {
        return ask(question, DEFAULT_TOP_K);
    }

    public String ask(String question, int topK) {
        List<CodeChunk> chunks = retrieve(question, topK);
        if (chunks.isEmpty()) {
            return "未在代码知识库中检索到相关代码。";
        }
        String prompt = buildPrompt(question, chunks);
        return dashScopeClient.chat(prompt);
    }

    /**
     * 仅检索，不调用 LLM。返回 topK 代码块。
     */
    public List<CodeChunk> retrieve(String question, int topK) {
        List<Float> queryVec = dashScopeClient.embed(question);
        List<CodeChunk> chunks = qdrantClient.search(queryVec, topK);
        log.info("RAG 检索: question={} 命中 {} 个 chunk", question, chunks.size());
        return chunks;
    }

    private String buildPrompt(String question, List<CodeChunk> chunks) {
        StringBuilder ctx = new StringBuilder();
        int used = 0;
        for (CodeChunk c : chunks) {
            String block = formatChunk(c);
            if (used + block.length() > MAX_CONTEXT_CHARS) break;
            ctx.append(block).append("\n---\n");
            used += block.length();
        }
        return "你是代码助手。根据以下代码片段回答用户问题。"
            + "如果代码片段不足以下结论，请说明。回答末尾列出引用的文件路径。\n\n"
            + "代码片段：\n" + ctx + "\n"
            + "用户问题：" + question;
    }

    private String formatChunk(CodeChunk c) {
        StringBuilder sb = new StringBuilder();
        sb.append("【").append(c.getClassName()).append("#")
            .append(c.getMethodName()).append("】\n");
        sb.append("位置: ").append(c.getFilePath()).append(":")
            .append(c.getStartLine()).append("-").append(c.getEndLine()).append("\n");
        sb.append("签名: ").append(c.getSignature()).append("\n");
        if (c.getCalls() != null && !c.getCalls().isEmpty()) {
            sb.append("调用: ").append(c.getCalls()).append("\n");
        }
        if (c.getSourceSnippet() != null && !c.getSourceSnippet().isEmpty()) {
            String snip = c.getSourceSnippet();
            if (snip.length() > 800) snip = snip.substring(0, 800) + "...";
            sb.append("源码:\n").append(snip).append("\n");
        }
        return sb.toString();
    }
}
