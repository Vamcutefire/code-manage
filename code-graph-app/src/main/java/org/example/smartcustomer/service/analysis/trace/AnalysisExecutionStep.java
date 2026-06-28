package org.example.smartcustomer.service.analysis.trace;

import lombok.Data;

@Data
public class AnalysisExecutionStep {
    private String id;
    private String stage;
    private String title;
    private String detail;
    private String status;
    private String dataSource;
    private long startedAt;
    private long endedAt;
    private long durationMs;
    private boolean llmCall;
    private String modelName;
    private int inputTokens;
    private int outputTokens;
    private int totalTokens;
    private boolean estimatedTokens;
}
