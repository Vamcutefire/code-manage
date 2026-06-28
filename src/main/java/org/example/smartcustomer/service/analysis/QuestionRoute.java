package org.example.smartcustomer.service.analysis;

import lombok.Data;
import org.example.smartcustomer.service.analysis.capability.AnalysisCapabilityOption;

import java.util.ArrayList;
import java.util.List;

@Data
public class QuestionRoute {
    private String capability = "unknown";
    private String capabilityLabel = "不确定";
    private double capabilityConfidence;
    private boolean needsCapabilityConfirmation;
    private List<AnalysisCapabilityOption> capabilityOptions = new ArrayList<>();
    private String mode = "execute";
    private String taskType = "lookup";
    private String targetType = "unknown";
    private List<String> targetHints = new ArrayList<>();
    private List<String> businessTerms = new ArrayList<>();
    private List<String> entityHints = new ArrayList<>();
    private List<String> possibleActions = new ArrayList<>();
    private String possibleTarget = "";
    private String scope = "system";
    private double confidence;
    private boolean needsClarification;
    private List<String> clarificationQuestions = new ArrayList<>();
    private List<String> candidateTasks = new ArrayList<>();
    private List<String> reasons = new ArrayList<>();
    private String nextAction = "return_candidates";
}
