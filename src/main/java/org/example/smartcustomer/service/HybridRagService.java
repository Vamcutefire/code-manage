package org.example.smartcustomer.service;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.dto.CodeChunk;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 混合检索 RAG 服务。
 *
 * 结合两路检索：
 *  1. Qdrant 向量检索（语义相似）→ 拿到相关代码片段
 *  2. Neo4j 图谱检索（关系追溯）→ 从代码片段中提取类名/方法名，
 *     查调用链、callers、callees、表使用、配置使用等关系
 *
 * 合并上下文后送 LLM 生成答案，答案同时携带代码引用和关系引用。
 */
@Slf4j
@Service
public class HybridRagService {

    private static final int VECTOR_TOP_K = 3;
    private static final int GRAPH_LIMIT = 3;

    private final CodeRagService codeRagService;
    private final KnowledgeGraphQueryService kgQueryService;
    private final DashScopeClient dashScopeClient;

    public HybridRagService(CodeRagService codeRagService,
                             KnowledgeGraphQueryService kgQueryService,
                             DashScopeClient dashScopeClient) {
        this.codeRagService = codeRagService;
        this.kgQueryService = kgQueryService;
        this.dashScopeClient = dashScopeClient;
    }

    /**
     * 混合检索问答。
     */
    public HybridAnswer ask(String question) {
        return ask(question, VECTOR_TOP_K);
    }

    public HybridAnswer ask(String question, int topK) {
        log.info("混合检索: {}", question);

        // 1. 向量检索
        List<CodeChunk> chunks = codeRagService.retrieve(question, topK);
        if (chunks.isEmpty()) {
            HybridAnswer answer = new HybridAnswer();
            answer.setAnswer("未检索到相关代码。");
            return answer;
        }

        // 2. 图谱关系检索
        List<GraphRelation> relations = retrieveRelations(chunks);

        // 3. 合并上下文 → LLM 生成
        String prompt = buildPrompt(question, chunks, relations);
        String llmAnswer = dashScopeClient.chat(prompt);

        // 4. 组装结果
        HybridAnswer answer = new HybridAnswer();
        answer.setAnswer(llmAnswer);
        answer.setCodeReferences(chunks.stream()
            .map(this::toCodeRef)
            .collect(Collectors.toList()));
        answer.setGraphReferences(relations);
        return answer;
    }

    /** 从向量检索结果中提取类名/方法名，查图谱关系 */
    private List<GraphRelation> retrieveRelations(List<CodeChunk> chunks) {
        List<GraphRelation> relations = new ArrayList<>();
        Set<String> seenMethods = new HashSet<>();
        Set<String> queriedClasses = new HashSet<>();

        for (CodeChunk chunk : chunks) {
            String className = chunk.getClassName();
            String methodName = chunk.getMethodName();
            if (className == null || methodName == null) continue;

            // 1. 先查当前 chunk 对应方法的 callers/callees
            String searchKey = className + "#" + methodName;
            if (!seenMethods.contains(searchKey)) {
                seenMethods.add(searchKey);
                queryMethodRelations(className + "#" + methodName, relations);
            }

            // 2. 对每个类，额外查该类所有方法的 callers（补全向量检索没返回的方法）
            if (!queriedClasses.contains(className)) {
                queriedClasses.add(className);
                try {
                    // 搜索类节点
                    List<Map<String, Object>> classNodes = kgQueryService.searchNodes(className, "Class", 1);
                    if (!classNodes.isEmpty()) {
                        String classLabel = (String) classNodes.get(0).get("label");
                        List<Map<String, Object>> classMethods = kgQueryService.findClassMethods(classLabel, 10);
                        for (Map<String, Object> m : classMethods) {
                            String methodLabel = (String) m.get("method");
                            if (methodLabel != null && !seenMethods.contains(methodLabel)) {
                                seenMethods.add(methodLabel);
                                queryMethodRelations(methodLabel, relations);
                            }
                        }
                    }
                } catch (Exception e) {
                    // 忽略
                }
            }
        }

        // 限制关系总数（避免 prompt 过长导致 LLM 超时）
        if (relations.size() > 15) {
            relations = relations.subList(0, 15);
        }
        return relations;
    }

    /** 查单个方法的 callers 和 callees */
    private void queryMethodRelations(String searchKey, List<GraphRelation> relations) {
        // 搜索方法节点
        List<Map<String, Object>> methodNodes = kgQueryService.searchNodes(searchKey, "Method", 1);
        if (methodNodes.isEmpty()) return;

        String methodLabel = (String) methodNodes.get(0).get("label");

        // 查 callers
        try {
            List<Map<String, Object>> callers = kgQueryService.findCallers(methodLabel, GRAPH_LIMIT);
            for (Map<String, Object> c : callers) {
                GraphRelation rel = new GraphRelation();
                rel.setMethod(methodLabel);
                rel.setRelationType("被调用");
                rel.setTarget(String.valueOf(c.get("caller")));
                rel.setLine(c.get("line") != null ? String.valueOf(c.get("line")) : "");
                relations.add(rel);
            }
        } catch (Exception e) {
            // 忽略单个查询失败
        }

        // 查 callees
        try {
            List<Map<String, Object>> callees = kgQueryService.findCallees(methodLabel, GRAPH_LIMIT);
            for (Map<String, Object> c : callees) {
                GraphRelation rel = new GraphRelation();
                rel.setMethod(methodLabel);
                rel.setRelationType("调用");
                rel.setTarget(String.valueOf(c.get("callee")));
                rel.setLine(c.get("line") != null ? String.valueOf(c.get("line")) : "");
                relations.add(rel);
            }
        } catch (Exception e) {
            // 忽略
        }
    }

    private String buildPrompt(String question, List<CodeChunk> chunks, List<GraphRelation> relations) {
        StringBuilder ctx = new StringBuilder();
        int used = 0;

        // 代码片段
        ctx.append("【相关代码片段】\n");
        for (CodeChunk c : chunks) {
            String block = formatChunk(c);
            if (used + block.length() > 3000) break;
            ctx.append(block).append("\n---\n");
            used += block.length();
        }

        // 图谱关系（精简，只取前 15 条）
        if (!relations.isEmpty()) {
            ctx.append("\n【代码关系（知识图谱）】\n");
            int count = 0;
            for (GraphRelation r : relations) {
                if (count >= 15) break;
                String line = String.format("- %s %s %s%s\n",
                    shortenMethod(r.getMethod()),
                    r.getRelationType(),
                    shortenMethod(r.getTarget()),
                    r.getLine().isEmpty() ? "" : " (行:" + r.getLine() + ")");
                if (used + line.length() > 4000) break;
                ctx.append(line);
                used += line.length();
                count++;
            }
        }

        return "你是一个资深的代码分析专家。请根据以下代码片段和代码关系，**深入分析**用户的问题。\n\n"
            + "分析要求：\n"
            + "1. 仔细阅读代码逻辑，从代码层面定位问题根源或解释实现原理\n"
            + "2. 如果用户描述了问题现象，要分析可能的代码层面原因（空指针、条件判断错误、异常未捕获、资源泄漏、并发问题等）\n"
            + "3. 引用具体的文件路径和行号作为证据\n"
            + "4. 如果代码片段不足以定位问题，明确指出需要看哪些额外代码\n"
            + "5. 回答用中文，结构清晰\n\n"
            + ctx + "\n"
            + "用户问题：" + question;
    }

    private String formatChunk(CodeChunk c) {
        StringBuilder sb = new StringBuilder();
        sb.append("【").append(shortenMethod(c.getClassName())).append("#")
            .append(c.getMethodName()).append("】\n");
        sb.append("位置: ").append(c.getFilePath()).append(":")
            .append(c.getStartLine()).append("-").append(c.getEndLine()).append("\n");
        sb.append("签名: ").append(c.getSignature()).append("\n");
        if (c.getSourceSnippet() != null && !c.getSourceSnippet().isEmpty()) {
            String snip = c.getSourceSnippet();
            if (snip.length() > 600) snip = snip.substring(0, 600) + "...";
            sb.append("源码:\n").append(snip).append("\n");
        }
        return sb.toString();
    }

    private String shortenMethod(String full) {
        if (full == null) return "";
        int idx = full.lastIndexOf('.');
        if (idx > 0 && idx < full.length() - 1) {
            return full.substring(idx + 1);
        }
        return full;
    }

    private CodeReference toCodeRef(CodeChunk c) {
        CodeReference ref = new CodeReference();
        ref.setClassName(c.getClassName());
        ref.setMethodName(c.getMethodName());
        ref.setFilePath(c.getFilePath());
        ref.setStartLine(c.getStartLine());
        ref.setEndLine(c.getEndLine());
        ref.setScore(c.getScore());
        return ref;
    }

    // ---------- 数据结构 ----------

    @Data
    public static class HybridAnswer {
        private String answer;
        private List<CodeReference> codeReferences;
        private List<GraphRelation> graphReferences;
    }

    @Data
    public static class CodeReference {
        private String className;
        private String methodName;
        private String filePath;
        private int startLine;
        private int endLine;
        private float score;
    }

    @Data
    public static class GraphRelation {
        private String method;
        private String relationType;  // "调用" / "被调用"
        private String target;
        private String line;
    }
}
