package org.example.smartcustomer.service.analysis.understanding;

import org.example.smartcustomer.service.analysis.QuestionUnderstandingResult;
import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * 问题理解结果的 schema 校验服务。
 *
 * 只校验结构和枚举值，不做业务事实判断。
 */
@Service
public class RouteSchemaValidator {
    private static final Set<String> TASK_TYPES = Set.of(
        "inventory", "diagnosis", "trace", "explain", "impact", "lookup", "unknown");
    private static final Set<String> TARGET_TYPES = Set.of(
        "endpoint", "method", "class", "config", "table", "external_call", "system", "unknown");
    private static final Set<String> SCOPES = Set.of(
        "all", "system", "business_domain", "selected_target");

    public void validate(QuestionUnderstandingResult result) {
        if (result == null) {
            throw new IllegalArgumentException("理解结果为空");
        }
        if (!TASK_TYPES.contains(result.getTaskType())) {
            throw new IllegalArgumentException("非法 taskType: " + result.getTaskType());
        }
        if (!TARGET_TYPES.contains(result.getTargetType())) {
            throw new IllegalArgumentException("非法 targetType: " + result.getTargetType());
        }
        if (!SCOPES.contains(result.getScope())) {
            throw new IllegalArgumentException("非法 scope: " + result.getScope());
        }
        if (result.getConfidence() < 0.0 || result.getConfidence() > 1.0) {
            throw new IllegalArgumentException("confidence 必须在 0 到 1 之间");
        }
    }
}
