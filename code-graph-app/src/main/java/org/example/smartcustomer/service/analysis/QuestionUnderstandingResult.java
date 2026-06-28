package org.example.smartcustomer.service.analysis;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 用户问题的结构化理解结果。
 *
 * 负责承载“用户想做什么、想查什么、涉及哪些业务词/实体、是否需要澄清”。
 * 该对象只表达理解结果，不直接决定执行哪个服务。
 */
@Data
public class QuestionUnderstandingResult {
    private String taskType = "unknown";
    private String targetType = "unknown";
    private List<String> businessTerms = new ArrayList<>();
    private List<String> entityHints = new ArrayList<>();
    private List<String> possibleActions = new ArrayList<>();
    private String possibleTarget = "";
    private String scope = "system";
    private double confidence;
    private boolean needsClarification;
    private List<String> clarificationQuestions = new ArrayList<>();
    private List<String> reasons = new ArrayList<>();

    public static QuestionUnderstandingResult unavailable(String reason) {
        QuestionUnderstandingResult result = new QuestionUnderstandingResult();
        result.setTaskType("unknown");
        result.setTargetType("unknown");
        result.setScope("system");
        result.setConfidence(0.0);
        result.setNeedsClarification(true);
        result.getReasons().add(reason == null || reason.isBlank() ? "LLM 不可用" : reason);
        result.getClarificationQuestions().add("请补充要分析的接口、方法、业务域、报错信息或入参。");
        return result;
    }
}
