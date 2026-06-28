package org.example.smartcustomer.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.dto.CodeChunk;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * L2 操作语义验证服务。
 *
 * 验证文档描述的操作行为（如"更新订单状态"）是否与代码实际逻辑匹配。
 *
 * 流程：
 *  1. 用 LLM 从文字中提取"操作声明"（operation claims）
 *     例如: {"operation":"更新订单状态","subject":"OrderService","action":"update"}
 *  2. 对每个操作声明，用 L1 验证找到相关类/方法
 *  3. 从向量库获取方法代码 + 从图谱获取调用链
 *  4. 把"操作描述"和"实际代码"一起给 LLM，让 LLM 判断是否一致
 *  5. 输出语义验证报告
 *
 * 与 L1 的区别：
 *  L1 只验证"引用是否存在"（表名/接口/配置是否存在）
 *  L2 验证"操作语义是否匹配"（文档说做A，代码实际是否做A）
 */
@Slf4j
@Service
public class L2VerificationService {

    private final DashScopeClient dashScopeClient;
    private final L1VerificationService l1Service;
    private final CodeRagService codeRagService;
    private final KnowledgeGraphQueryService kgQueryService;
    private final ObjectMapper mapper = new ObjectMapper();

    public L2VerificationService(DashScopeClient dashScopeClient,
                                  L1VerificationService l1Service,
                                  CodeRagService codeRagService,
                                  KnowledgeGraphQueryService kgQueryService) {
        this.dashScopeClient = dashScopeClient;
        this.l1Service = l1Service;
        this.codeRagService = codeRagService;
        this.kgQueryService = kgQueryService;
    }

    /**
     * L2 语义验证。
     * @param text 待验证的文字（文档/Jira描述）
     * @return 语义验证报告
     */
    public L2Report verify(String text) {
        log.info("L2 语义验证开始, 文本长度: {}", text.length());

        // Step 1: LLM 提取操作声明
        List<OperationClaim> claims = extractOperationClaims(text);
        log.info("提取到 {} 个操作声明", claims.size());

        if (claims.isEmpty()) {
            L2Report report = new L2Report();
            report.setText(text);
            report.setSummary("未提取到可验证的操作声明");
            report.setItems(Collections.emptyList());
            return report;
        }

        // Step 2 + 3 + 4: 逐个验证
        List<L2Item> items = new ArrayList<>();
        for (OperationClaim claim : claims) {
            L2Item item = verifyClaim(claim, text);
            items.add(item);
        }

        // 统计
        int passed = (int) items.stream().filter(i -> "consistent".equals(i.getVerdict())).count();
        int inconsistent = (int) items.stream().filter(i -> "inconsistent".equals(i.getVerdict())).count();
        int uncertain = (int) items.stream().filter(i -> "uncertain".equals(i.getVerdict())).count();

        L2Report report = new L2Report();
        report.setText(text);
        report.setItems(items);
        report.setTotal(items.size());
        report.setPassed(passed);
        report.setInconsistent(inconsistent);
        report.setUncertain(uncertain);
        report.setSummary(String.format("L2 语义验证 %d 项: %d 一致, %d 不一致, %d 不确定",
            items.size(), passed, inconsistent, uncertain));
        return report;
    }

    /** Step 1: 用 LLM 从文字中提取操作声明 */
    private List<OperationClaim> extractOperationClaims(String text) {
        String prompt = String.format(
            "分析以下文字，提取其中描述的「操作声明」。" +
            "操作声明是指文字中描述的、应该在代码中发生的操作行为。\n\n" +
            "文字：\n%s\n\n" +
            "请以 JSON 数组格式输出，每个元素包含：\n" +
            "- operation: 操作名称（如\"更新订单状态\"\"发送BIC消息\"）\n" +
            "- subject: 操作主体（类名或模块名，如提到的话）\n" +
            "- description: 操作的完整描述\n" +
            "- expectedBehavior: 预期的代码行为\n\n" +
            "只输出 JSON 数组，不要其他内容。如果没有操作声明，输出 []。",
            text);

        try {
            String response = dashScopeClient.chat(prompt);
            // 提取 JSON 数组
            String json = extractJson(response);
            if (json == null) return Collections.emptyList();
            return mapper.readValue(json, new TypeReference<List<OperationClaim>>() {});
        } catch (Exception e) {
            log.error("提取操作声明失败: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /** Step 2-4: 验证单个操作声明 */
    private L2Item verifyClaim(OperationClaim claim, String fullText) {
        L2Item item = new L2Item();
        item.setOperation(claim.getOperation());
        item.setSubject(claim.getSubject());
        item.setDescription(claim.getDescription());
        item.setExpectedBehavior(claim.getExpectedBehavior());

        // Step 2: 用 L1 找相关类/方法
        String searchText = claim.getSubject() != null
            ? claim.getSubject() + " " + claim.getOperation()
            : claim.getOperation();

        // 用向量检索找相关代码
        List<CodeChunk> chunks = codeRagService.retrieve(searchText, 3);
        if (chunks.isEmpty()) {
            item.setVerdict("uncertain");
            item.setReason("未检索到相关代码，无法验证");
            return item;
        }

        // 收集相关代码
        StringBuilder codeContext = new StringBuilder();
        Set<String> relatedMethods = new LinkedHashSet<>();
        for (CodeChunk c : chunks) {
            codeContext.append(formatChunk(c)).append("\n---\n");
            relatedMethods.add(c.getClassName() + "#" + c.getMethodName());
        }

        // Step 3: 从图谱获取调用链
        StringBuilder graphContext = new StringBuilder();
        for (String methodKey : relatedMethods) {
            try {
                List<Map<String, Object>> nodes = kgQueryService.searchNodes(methodKey, "Method", 1);
                if (!nodes.isEmpty()) {
                    String methodLabel = (String) nodes.get(0).get("label");
                    List<Map<String, Object>> callees = kgQueryService.findCallees(methodLabel, 5);
                    for (Map<String, Object> c : callees) {
                        graphContext.append("  调用: ").append(c.get("callee")).append("\n");
                    }
                    List<Map<String, Object>> callers = kgQueryService.findCallers(methodLabel, 3);
                    for (Map<String, Object> c : callers) {
                        graphContext.append("  被调用: ").append(c.get("caller")).append("\n");
                    }
                }
            } catch (Exception e) {
                // 忽略
            }
        }

        // Step 4: LLM 判断语义一致性
        String judgePrompt = buildJudgePrompt(claim, codeContext.toString(), graphContext.toString());
        try {
            String response = dashScopeClient.chat(judgePrompt);
            LLMJudgment judgment = parseJudgment(response);
            item.setVerdict(judgment.getVerdict());
            item.setReason(judgment.getReason());
            item.setActualBehavior(judgment.getActualBehavior());
        } catch (Exception e) {
            item.setVerdict("uncertain");
            item.setReason("LLM 判断失败: " + e.getMessage());
        }

        item.setRelatedMethods(new ArrayList<>(relatedMethods));
        return item;
    }

    private String buildJudgePrompt(OperationClaim claim, String codeContext, String graphContext) {
        return String.format(
            "你是代码审查专家。请判断以下「操作声明」与「实际代码」在语义上是否一致。\n\n" +
            "【操作声明】\n" +
            "操作: %s\n" +
            "主体: %s\n" +
            "描述: %s\n" +
            "预期行为: %s\n\n" +
            "【实际代码】\n%s\n\n" +
            "【代码调用关系】\n%s\n\n" +
            "请判断代码的实际行为是否与操作声明一致，并以 JSON 格式输出：\n" +
            "{\n" +
            "  \"verdict\": \"consistent\" 或 \"inconsistent\" 或 \"uncertain\",\n" +
            "  \"actualBehavior\": \"代码实际做了什么（简要描述）\",\n" +
            "  \"reason\": \"判断理由\"\n" +
            "}\n" +
            "判断标准：\n" +
            "- consistent: 代码行为与声明一致\n" +
            "- inconsistent: 代码行为与声明矛盾（如声明说更新但代码实际是删除）\n" +
            "- uncertain: 代码信息不足以判断\n" +
            "只输出 JSON，不要其他内容。",
            claim.getOperation(),
            claim.getSubject() == null ? "未指定" : claim.getSubject(),
            claim.getDescription(),
            claim.getExpectedBehavior() == null ? "未指定" : claim.getExpectedBehavior(),
            codeContext,
            graphContext.isEmpty() ? "无图谱关系信息" : graphContext.toString());
    }

    private LLMJudgment parseJudgment(String response) {
        try {
            String json = extractJson(response);
            if (json == null) {
                LLMJudgment j = new LLMJudgment();
                j.setVerdict("uncertain");
                j.setReason("无法解析 LLM 响应: " + response.substring(0, Math.min(200, response.length())));
                return j;
            }
            return mapper.readValue(json, LLMJudgment.class);
        } catch (Exception e) {
            LLMJudgment j = new LLMJudgment();
            j.setVerdict("uncertain");
            j.setReason("解析失败: " + e.getMessage());
            return j;
        }
    }

    /** 从 LLM 响应中提取 JSON */
    private String extractJson(String response) {
        if (response == null) return null;
        // 找第一个 [ 或 { 到最后一个 ] 或 }
        int startArr = response.indexOf('[');
        int startObj = response.indexOf('{');
        int start = -1;
        char endChar = 0;
        if (startArr >= 0 && (startObj < 0 || startArr < startObj)) {
            start = startArr;
            endChar = ']';
        } else if (startObj >= 0) {
            start = startObj;
            endChar = '}';
        }
        if (start < 0) return null;
        int end = response.lastIndexOf(endChar);
        if (end <= start) return null;
        return response.substring(start, end + 1);
    }

    private String formatChunk(CodeChunk c) {
        StringBuilder sb = new StringBuilder();
        sb.append("类: ").append(c.getClassName()).append("\n");
        sb.append("方法: ").append(c.getSignature()).append("\n");
        sb.append("文件: ").append(c.getFilePath()).append(":")
            .append(c.getStartLine()).append("-").append(c.getEndLine()).append("\n");
        if (c.getSourceSnippet() != null && !c.getSourceSnippet().isEmpty()) {
            String snip = c.getSourceSnippet();
            if (snip.length() > 500) snip = snip.substring(0, 500) + "...";
            sb.append("源码:\n").append(snip).append("\n");
        }
        return sb.toString();
    }

    // ---------- 数据结构 ----------

    @Data
    public static class OperationClaim {
        private String operation;
        private String subject;
        private String description;
        private String expectedBehavior;
    }

    @Data
    public static class LLMJudgment {
        private String verdict;       // consistent / inconsistent / uncertain
        private String actualBehavior;
        private String reason;
    }

    @Data
    public static class L2Item {
        private String operation;
        private String subject;
        private String description;
        private String expectedBehavior;
        private String verdict;        // consistent / inconsistent / uncertain
        private String actualBehavior;
        private String reason;
        private List<String> relatedMethods;
    }

    @Data
    public static class L2Report {
        private String text;
        private List<L2Item> items;
        private int total;
        private int passed;
        private int inconsistent;
        private int uncertain;
        private String summary;
    }
}
