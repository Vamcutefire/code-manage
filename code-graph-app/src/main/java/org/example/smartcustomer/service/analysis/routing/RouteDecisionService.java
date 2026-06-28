package org.example.smartcustomer.service.analysis.routing;

import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.QuestionUnderstandingResult;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 路由决策服务。
 *
 * 综合 LLM 结构化理解和事实证据，决定执行、返回候选或让用户澄清。
 */
@Service
public class RouteDecisionService {

    public QuestionRoute decide(String question,
                                QuestionUnderstandingResult understanding,
                                EvidenceGroundingService.GroundedEvidence evidence) {
        QuestionRoute route = new QuestionRoute();
        copyUnderstanding(route, understanding);
        mergeEvidence(route, evidence);
        applyDeterministicCorrections(question, route, understanding, evidence);

        if (shouldClarify(route, evidence)) {
            clarify(route, evidence);
        } else {
            route.setMode("execute");
            route.setNeedsClarification(false);
            route.setNextAction(resolveNextAction(route));
        }
        return route;
    }

    private void copyUnderstanding(QuestionRoute route, QuestionUnderstandingResult understanding) {
        route.setTaskType(normalize(understanding.getTaskType(), "lookup"));
        route.setTargetType(normalize(understanding.getTargetType(), "unknown"));
        route.setBusinessTerms(new ArrayList<>(understanding.getBusinessTerms()));
        route.setEntityHints(new ArrayList<>(understanding.getEntityHints()));
        route.setTargetHints(new ArrayList<>(understanding.getEntityHints()));
        route.setPossibleActions(new ArrayList<>(understanding.getPossibleActions()));
        route.setPossibleTarget(understanding.getPossibleTarget());
        route.setScope(normalize(understanding.getScope(), "system"));
        route.setConfidence(understanding.getConfidence());
        route.setNeedsClarification(understanding.isNeedsClarification());
        route.setClarificationQuestions(new ArrayList<>(understanding.getClarificationQuestions()));
        route.setReasons(new ArrayList<>(understanding.getReasons()));
    }

    private void mergeEvidence(QuestionRoute route, EvidenceGroundingService.GroundedEvidence evidence) {
        for (String term : evidence.getBusinessTerms()) {
            addUnique(route.getBusinessTerms(), term);
            addUnique(route.getTargetHints(), term);
        }
        for (String hint : evidence.getEntityHints()) {
            addUnique(route.getEntityHints(), hint);
            addUnique(route.getTargetHints(), hint);
        }
        route.getReasons().addAll(evidence.getReasons());
    }

    private void applyDeterministicCorrections(String question, QuestionRoute route,
                                               QuestionUnderstandingResult understanding,
                                               EvidenceGroundingService.GroundedEvidence evidence) {
        String text = question == null ? "" : question;
        boolean inventoryWords = containsAny(text, "有哪些", "所有", "全部", "列表", "盘点", "列出");
        boolean endpointWords = containsAny(text, "API", "接口", "端点") || text.toLowerCase().contains("endpoint");
        if (inventoryWords && ("endpoint".equals(route.getTargetType()) || endpointWords)) {
            route.setTaskType("inventory");
            route.setTargetType("endpoint");
            route.setConfidence(Math.max(route.getConfidence(), 0.82));
        }
        if ("unknown".equals(route.getTaskType()) || route.getConfidence() < 0.35) {
            if (containsAny(text, "影响哪些", "谁依赖", "依赖谁", "改了会怎样", "影响面")) {
                route.setTaskType("impact");
                route.setConfidence(Math.max(route.getConfidence(), 0.65));
            } else if (inventoryWords) {
                route.setTaskType("inventory");
                route.setConfidence(Math.max(route.getConfidence(), 0.6));
            } else if (containsAny(text, "为什么", "无数据", "没数据", "报错", "失败", "超时", "异常", "原因")) {
                route.setTaskType("diagnosis");
                route.setConfidence(Math.max(route.getConfidence(), 0.55));
            } else if (containsAny(text, "调用了谁", "调用哪些", "调用了哪些", "链路", "上下游", "调用链")) {
                route.setTaskType("trace");
                route.setConfidence(Math.max(route.getConfidence(), 0.55));
            }
        }
        if ("unknown".equals(route.getTargetType())) {
            if (endpointWords) {
                route.setTargetType("endpoint");
                route.setConfidence(Math.max(route.getConfidence(), 0.6));
            } else if (containsAny(text, "配置", "配置项") || text.toLowerCase().contains("properties")
                || text.toLowerCase().contains("yml") || text.toLowerCase().contains("key")) {
                route.setTargetType("config");
                route.setConfidence(Math.max(route.getConfidence(), 0.6));
            } else if (containsAny(text, "表", "数据库", "mapper", "sql") || text.toLowerCase().contains("table")) {
                route.setTargetType("table");
                route.setConfidence(Math.max(route.getConfidence(), 0.6));
            } else if (text.matches(".*\\b[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+\\b.*")) {
                route.setTargetType("method");
                route.setConfidence(Math.max(route.getConfidence(), 0.6));
            }
        }
        // scope 判断原则：证据层的作用是补充查询线索，不是改变用户意图。
        // - LLM 可用时：用 LLM 从用户问题中提取的原始 businessTerms 判断，
        //   不用 mergeEvidence 后膨胀的 route.businessTerms（混入了意图词典匹配的噪声词）。
        // - LLM 不可用时：LLM 没机会提取业务词，降级看证据层是否命中了业务意图词典，
        //   有命中说明用户问题确实包含业务域限定词，走 business_domain。
        boolean llmAvailable = understanding != null && understanding.getConfidence() > 0;
        boolean llmHasBusinessTerms = llmAvailable
            && understanding.getBusinessTerms() != null
            && !understanding.getBusinessTerms().isEmpty();
        boolean evidenceHasBusinessTerms = evidence != null
            && !evidence.getBusinessTerms().isEmpty();
        boolean hasBusinessDomain = llmHasBusinessTerms || (!llmAvailable && evidenceHasBusinessTerms);
        if ("inventory".equals(route.getTaskType()) && "endpoint".equals(route.getTargetType())) {
            route.setScope(hasBusinessDomain ? "business_domain" : "all");
            route.setConfidence(Math.max(route.getConfidence(), 0.82));
        }
        if ("diagnosis".equals(route.getTaskType()) && hasBusinessDomain) {
            route.setScope("business_domain");
        }
        if ("impact".equals(route.getTaskType()) && "unknown".equals(route.getTargetType())) {
            route.setTargetType("method");
        }
        if ("trace".equals(route.getTaskType()) && !"unknown".equals(route.getTargetType()) && !route.getTargetHints().isEmpty()) {
            route.setScope("selected_target");
        }
    }

    private boolean shouldClarify(QuestionRoute route, EvidenceGroundingService.GroundedEvidence evidence) {
        if (route.isNeedsClarification() && route.getConfidence() < 0.45 && evidence.getBusinessTerms().isEmpty()
            && evidence.getEntityHints().isEmpty() && evidence.getMethodLabels().isEmpty()) {
            return true;
        }
        return "unknown".equals(route.getTargetType()) && route.getConfidence() < 0.45;
    }

    private void clarify(QuestionRoute route, EvidenceGroundingService.GroundedEvidence evidence) {
        route.setMode("clarification");
        route.setNeedsClarification(true);
        route.setNextAction("ask_clarification");
        route.setCandidateTasks(candidateTasks(route, evidence));
        if (route.getClarificationQuestions().isEmpty()) {
            route.getClarificationQuestions().add("请补充要分析的接口、方法、业务域、报错信息或入参。");
        }
    }

    private List<String> candidateTasks(QuestionRoute route, EvidenceGroundingService.GroundedEvidence evidence) {
        List<String> tasks = new ArrayList<>();
        if (!evidence.getBusinessTerms().isEmpty() && evidence.isEndpointTarget()) {
            tasks.add("查找“" + evidence.getBusinessTerms().get(0) + "”相关接口");
        }
        if (!evidence.getMethodLabels().isEmpty()) {
            tasks.add("分析目标方法调用链");
        }
        if (!"unknown".equals(route.getTaskType())) {
            tasks.add("继续执行：" + route.getTaskType());
        }
        if (tasks.isEmpty()) {
            tasks.add("补充接口/方法/业务域后继续分析");
        }
        return tasks;
    }

    private String resolveNextAction(QuestionRoute route) {
        if ("inventory".equals(route.getTaskType())) {
            return "return_inventory";
        }
        if ("diagnosis".equals(route.getTaskType())) {
            return "return_candidates";
        }
        if ("trace".equals(route.getTaskType()) && !route.getTargetHints().isEmpty()) {
            return "deep_analyze";
        }
        return "return_candidates";
    }

    private boolean containsAny(String text, String... tokens) {
        for (String token : tokens) {
            if (text.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value, String fallback) {
        return value == null || value.isBlank() || "unknown".equals(value) ? fallback : value;
    }

    private void addUnique(List<String> values, String value) {
        if (value != null && !value.isBlank() && !values.contains(value)) {
            values.add(value);
        }
    }
}
