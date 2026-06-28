package org.example.smartcustomer.service.analysis.trace;

import lombok.Data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Data
public class AnalysisTrace {
    private String conversationId;
    private String question;
    private long startedAt;
    private long updatedAt;
    private List<AnalysisExecutionStep> steps = Collections.synchronizedList(new ArrayList<>());
    private int totalInputTokens;
    private int totalOutputTokens;
    private int totalTokens;
    private int modelCalls;
}
