package org.example.smartcustomer.service.analysis.intent;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.entity.IntentDict;
import org.example.smartcustomer.service.KnowledgeGraphQueryService;
import org.example.smartcustomer.service.KnowledgeManagementService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 问题意图识别服务。
 *
 * 负责：
 * - 从用户自然语言中提取任务分数、目标对象分数、候选业务/实体提示词。
 * - 合并规则、意图词典、知识图谱命中等证据。
 *
 * 不负责：
 * - 决定最终执行哪条分析链路。
 * - 查询 endpoint 清单、读取源码或调用 LLM。
 *
 * 输入：
 * - 用户原始问题。
 *
 * 输出：
 * - 可供路由器组装 QuestionRoute 的意图证据。
 */
@Slf4j
@Service
public class QuestionIntentService {

    private static final Pattern METHOD_HINT = Pattern.compile("\\b[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+\\b");

    private final KnowledgeGraphQueryService kgQueryService;
    private final KnowledgeManagementService kmService;

    public QuestionIntentService(KnowledgeGraphQueryService kgQueryService,
                                 KnowledgeManagementService kmService) {
        this.kgQueryService = kgQueryService;
        this.kmService = kmService;
    }

    public IntentEvidence analyze(String question) {
        String text = question == null ? "" : question.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        IntentEvidence evidence = new IntentEvidence();

        // 任务类型回答“用户想做什么”：盘点、诊断、链路、解释、影响面等。
        scoreTask(text, lower, evidence.getTaskScores(), evidence.getReasons());
        // 目标类型回答“用户想看什么对象”：接口、方法、配置、表、外部调用等。
        scoreTarget(text, lower, evidence.getTargetScores(), evidence.getReasons());
        // targetHints 是后续缩小范围的关键线索，例如“余位查询”或“AvApi.query”。
        evidence.setHints(extractTargetHints(text));
        // 外部证据只加分，不直接替代规则结论；这样可以保留可解释的混合评分。
        addEvidenceScores(text, evidence.getHints(), evidence.getTaskScores(), evidence.getTargetScores(), evidence.getReasons());
        return evidence;
    }

    private void scoreTask(String text, String lower, Map<String, Double> scores, List<String> reasons) {
        // 清单/盘点类问题优先识别为 inventory。注意：当前还没有在这里区分全量盘点和业务域盘点。
        if (containsAny(text, "有哪些", "所有", "全部", "列表", "盘点", "列出") || lower.contains("list")) {
            add(scores, "inventory", 0.75);
            reasons.add("命中盘点类表达");
        }
        // 故障类表达进入 diagnosis，后续会走候选入口 + 缺失参数收集流程。
        if (containsAny(text, "为什么", "无数据", "没数据", "报错", "失败", "超时", "异常", "原因")) {
            add(scores, "diagnosis", 0.7);
            reasons.add("命中故障诊断表达");
        }
        // 链路类表达进入 trace，通常需要用户给出方法/类/接口名称作为目标。
        if (containsAny(text, "调用了谁", "调用哪些", "调用了哪些", "链路", "上下游", "走到哪里", "调用链")) {
            add(scores, "trace", 0.7);
            reasons.add("命中链路追踪表达");
        }
        // 影响面问题通常从目标方法/配置/表反查依赖方。
        if (containsAny(text, "影响哪些", "谁依赖", "依赖谁", "改了会怎样", "影响面")) {
            add(scores, "impact", 0.85);
            reasons.add("命中影响面分析表达");
        }
        // explain 只用于代码/实体说明，事实枚举不依赖 LLM。
        if (containsAny(text, "是什么", "干什么", "说明", "解释")) {
            add(scores, "explain", 0.6);
            reasons.add("命中解释类表达");
        }
        add(scores, "lookup", 0.2);
    }

    private void scoreTarget(String text, String lower, Map<String, Double> scores, List<String> reasons) {
        // endpoint 是当前智能对话最常见目标，对应 Neo4j 的 Endpoint 节点。
        if (containsAny(text, "API", "接口", "端点") || lower.contains("endpoint") || lower.contains("url")) {
            add(scores, "endpoint", 0.7);
            reasons.add("命中接口/端点目标");
        }
        // 配置、表、外部调用等目标用于确定走哪个图谱节点类型。
        if (containsAny(text, "配置", "配置项") || lower.contains("properties") || lower.contains("yml") || lower.contains("key")) {
            add(scores, "config", 0.75);
            reasons.add("命中配置目标");
        }
        if (containsAny(text, "表", "数据库", "mapper", "sql") || lower.contains("table")) {
            add(scores, "table", 0.7);
            reasons.add("命中表/SQL目标");
        }
        if (containsAny(text, "外部接口", "下游") || lower.contains("http") || lower.contains("rpc") || lower.contains("idl")) {
            add(scores, "external_call", 0.7);
            reasons.add("命中外部调用目标");
        }
        // Java 风格短名会作为 method 目标，例如 AvApi.query 或 ATS.AVD.AvApi.query。
        if (METHOD_HINT.matcher(text).find() || text.contains("#") || containsAny(text, "方法", "类名")) {
            add(scores, "method", 0.6);
            reasons.add("命中方法/类目标");
        }
    }

    private void addEvidenceScores(String text, List<String> hints, Map<String, Double> taskScores,
                                   Map<String, Double> targetScores, List<String> reasons) {
        try {
            // 意图词典目前只作为诊断倾向证据。后续业务域盘点可以在这里扩展为 business_domain 证据。
            List<IntentDict> intents = kmService.matchIntents("ats-avd", text);
            if (intents != null && !intents.isEmpty()) {
                add(taskScores, "diagnosis", 0.1);
                reasons.add("命中业务意图词典 " + intents.size() + " 条");
            }
        } catch (Exception e) {
            log.debug("意图证据评分失败: {}", e.getMessage());
        }
        for (String hint : hints) {
            try {
                // 如果 hint 能直接命中 Method 节点，提升 method 目标分。
                if (!kgQueryService.searchNodes(hint, "Method", 5).isEmpty()) {
                    add(targetScores, "method", 0.25);
                    reasons.add("图谱命中方法实体：" + hint);
                }
            } catch (Exception e) {
                log.debug("图谱证据评分失败: {}", e.getMessage());
            }
        }
    }

    private List<String> extractTargetHints(String text) {
        List<String> hints = new ArrayList<>();
        // 目前只抽取少量已知业务词。后续“查询余位相关接口”应扩展为更通用的业务词/同义词识别。
        if (text.contains("实时余位查询")) {
            hints.add("实时余位查询");
        } else if (text.contains("余位查询")) {
            hints.add("余位查询");
        }
        // 抽取 Java 风格实体短名，供 CodeMatchService 做别名解析和图谱匹配。
        Matcher matcher = METHOD_HINT.matcher(text);
        while (matcher.find()) {
            String hint = matcher.group();
            if (!hint.equalsIgnoreCase("api") && !hints.contains(hint)) {
                hints.add(hint);
            }
        }
        return hints;
    }

    private void add(Map<String, Double> scores, String key, double value) {
        scores.merge(key, value, Double::sum);
    }

    private boolean containsAny(String text, String... tokens) {
        for (String token : tokens) {
            if (text.contains(token)) {
                return true;
            }
        }
        return false;
    }

    @Data
    public static class IntentEvidence {
        private Map<String, Double> taskScores = new LinkedHashMap<>();
        private Map<String, Double> targetScores = new LinkedHashMap<>();
        private List<String> hints = new ArrayList<>();
        private List<String> reasons = new ArrayList<>();
    }
}
