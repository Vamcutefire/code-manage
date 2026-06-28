package org.example.smartcustomer.service.analysis.understanding;

import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.QuestionUnderstandingResult;
import org.example.smartcustomer.service.analysis.trace.AnalysisTraceService;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
public class QuestionMemoryDriftChecker {

    private final QuestionUnderstandingService questionUnderstandingService;
    private final AnalysisTraceService analysisTraceService;

    public QuestionMemoryDriftChecker(QuestionUnderstandingService questionUnderstandingService,
                                      AnalysisTraceService analysisTraceService) {
        this.questionUnderstandingService = questionUnderstandingService;
        this.analysisTraceService = analysisTraceService;
    }

    public void checkAsync(String conversationId, String question, QuestionRoute reusedRoute) {
        if (reusedRoute == null) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            try (AnalysisTraceService.TraceScope ignored = analysisTraceService.open(conversationId)) {
                analysisTraceService.recordStep("QUESTION_MEMORY_DRIFT", "异步一致性检查",
                    "调用 LLM 重新理解，并与历史问题记忆对比", "LLM");
                QuestionUnderstandingResult fresh = questionUnderstandingService.understandByLlm(question);
                DriftResult result = compare(reusedRoute, fresh);
                analysisTraceService.recordStep("QUESTION_MEMORY_DRIFT_RESULT",
                    result.consistent ? "问题记忆一致" : "问题记忆可能漂移",
                    result.message, "QuestionMemoryDriftChecker");
            } catch (Exception e) {
                log.debug("问题记忆漂移检查失败: {}", e.getMessage());
                try (AnalysisTraceService.TraceScope ignored = analysisTraceService.open(conversationId)) {
                    analysisTraceService.recordStep("QUESTION_MEMORY_DRIFT_FAILED",
                        "问题记忆一致性检查失败", e.getMessage(), "QuestionMemoryDriftChecker");
                }
            }
        });
    }

    private DriftResult compare(QuestionRoute reusedRoute, QuestionUnderstandingResult fresh) {
        Set<String> diffs = new LinkedHashSet<>();
        if (!same(reusedRoute.getTaskType(), fresh.getTaskType())) {
            diffs.add("任务类型 " + reusedRoute.getTaskType() + " -> " + fresh.getTaskType());
        }
        if (!same(reusedRoute.getTargetType(), fresh.getTargetType())) {
            diffs.add("目标类型 " + reusedRoute.getTargetType() + " -> " + fresh.getTargetType());
        }
        if (!same(reusedRoute.getScope(), fresh.getScope())) {
            diffs.add("范围 " + reusedRoute.getScope() + " -> " + fresh.getScope());
        }
        if (!overlapEnough(reusedRoute.getBusinessTerms(), fresh.getBusinessTerms())) {
            diffs.add("业务词不一致");
        }
        DriftResult result = new DriftResult();
        result.consistent = diffs.isEmpty();
        result.message = diffs.isEmpty()
            ? "历史理解与 LLM 重新理解一致"
            : "发现差异：" + String.join("；", diffs);
        return result;
    }

    private boolean same(String left, String right) {
        String l = left == null ? "" : left;
        String r = right == null ? "" : right;
        return l.equals(r);
    }

    private boolean overlapEnough(java.util.List<String> left, java.util.List<String> right) {
        if ((left == null || left.isEmpty()) && (right == null || right.isEmpty())) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        for (String value : left) {
            if (right.contains(value)) {
                return true;
            }
        }
        return false;
    }

    private static class DriftResult {
        private boolean consistent;
        private String message;
    }
}
