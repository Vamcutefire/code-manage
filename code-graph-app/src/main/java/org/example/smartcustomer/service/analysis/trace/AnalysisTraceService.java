package org.example.smartcustomer.service.analysis.trace;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AnalysisTraceService {

    private final Map<String, AnalysisTrace> traces = new ConcurrentHashMap<>();
    private final ThreadLocal<String> currentConversationId = new ThreadLocal<>();

    public void begin(String conversationId, String question) {
        if (conversationId == null || conversationId.isBlank()) {
            return;
        }
        AnalysisTrace trace = traces.computeIfAbsent(conversationId, id -> {
            AnalysisTrace created = new AnalysisTrace();
            created.setConversationId(id);
            created.setStartedAt(System.currentTimeMillis());
            return created;
        });
        if (question != null && !question.isBlank()) {
            trace.setQuestion(question);
        }
        trace.setUpdatedAt(System.currentTimeMillis());
    }

    public TraceScope open(String conversationId) {
        String previous = currentConversationId.get();
        if (conversationId != null && !conversationId.isBlank()) {
            currentConversationId.set(conversationId);
        }
        return new TraceScope(previous);
    }

    public String currentConversationId() {
        return currentConversationId.get();
    }

    public AnalysisExecutionStep startStep(String stage, String title, String detail, String dataSource) {
        String conversationId = currentConversationId.get();
        if (conversationId == null || conversationId.isBlank()) {
            return null;
        }
        AnalysisExecutionStep step = new AnalysisExecutionStep();
        step.setId(UUID.randomUUID().toString());
        step.setStage(stage);
        step.setTitle(title);
        step.setDetail(detail);
        step.setDataSource(dataSource);
        step.setStatus("running");
        step.setStartedAt(System.currentTimeMillis());
        append(conversationId, step);
        return step;
    }

    public void finishStep(AnalysisExecutionStep step, String status, String detail) {
        if (step == null) {
            return;
        }
        step.setStatus(status);
        if (detail != null && !detail.isBlank()) {
            step.setDetail(detail);
        }
        step.setEndedAt(System.currentTimeMillis());
        step.setDurationMs(Math.max(0, step.getEndedAt() - step.getStartedAt()));
        touch(currentConversationId.get());
    }

    public void recordStep(String stage, String title, String detail, String dataSource) {
        AnalysisExecutionStep step = startStep(stage, title, detail, dataSource);
        finishStep(step, "success", detail);
    }

    public void recordLlmCall(String modelName, String input, String output,
                              Integer inputTokens, Integer outputTokens, Integer totalTokens,
                              boolean estimatedTokens, long durationMs) {
        String conversationId = currentConversationId.get();
        recordLlmCall(conversationId, modelName, input, output, inputTokens, outputTokens, totalTokens,
            estimatedTokens, durationMs);
    }

    public void recordLlmCall(String conversationId, String modelName, String input, String output,
                              Integer inputTokens, Integer outputTokens, Integer totalTokens,
                              boolean estimatedTokens, long durationMs) {
        if (conversationId == null || conversationId.isBlank()) {
            return;
        }
        int promptTokens = inputTokens == null ? estimateTokens(input) : inputTokens;
        int completionTokens = outputTokens == null ? estimateTokens(output) : outputTokens;
        int tokens = totalTokens == null ? promptTokens + completionTokens : totalTokens;

        AnalysisExecutionStep step = new AnalysisExecutionStep();
        step.setId(UUID.randomUUID().toString());
        step.setStage("LLM_CALL");
        step.setTitle("模型调用");
        step.setDetail("调用模型生成或修正分析内容");
        step.setStatus("success");
        step.setDataSource("LLM");
        step.setStartedAt(System.currentTimeMillis() - Math.max(0, durationMs));
        step.setEndedAt(System.currentTimeMillis());
        step.setDurationMs(Math.max(0, durationMs));
        step.setLlmCall(true);
        step.setModelName(modelName);
        step.setInputTokens(promptTokens);
        step.setOutputTokens(completionTokens);
        step.setTotalTokens(tokens);
        step.setEstimatedTokens(estimatedTokens || inputTokens == null || outputTokens == null || totalTokens == null);
        append(conversationId, step);
    }

    public AnalysisTrace getTrace(String conversationId) {
        AnalysisTrace trace = traces.get(conversationId);
        if (trace == null) {
            AnalysisTrace empty = new AnalysisTrace();
            empty.setConversationId(conversationId);
            return empty;
        }
        AnalysisTrace copy = new AnalysisTrace();
        copy.setConversationId(trace.getConversationId());
        copy.setQuestion(trace.getQuestion());
        copy.setStartedAt(trace.getStartedAt());
        copy.setUpdatedAt(trace.getUpdatedAt());
        List<AnalysisExecutionStep> steps;
        synchronized (trace.getSteps()) {
            steps = new ArrayList<>(trace.getSteps());
        }
        steps.sort(Comparator.comparingLong(AnalysisExecutionStep::getStartedAt));
        copy.setSteps(steps);
        int input = 0;
        int output = 0;
        int total = 0;
        int calls = 0;
        for (AnalysisExecutionStep step : steps) {
            if (!step.isLlmCall()) {
                continue;
            }
            calls++;
            input += step.getInputTokens();
            output += step.getOutputTokens();
            total += step.getTotalTokens();
        }
        copy.setTotalInputTokens(input);
        copy.setTotalOutputTokens(output);
        copy.setTotalTokens(total);
        copy.setModelCalls(calls);
        return copy;
    }

    public int estimateTokens(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        int cjk = 0;
        int ascii = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN) {
                cjk++;
            } else if (!Character.isWhitespace(ch)) {
                ascii++;
            }
        }
        return (int) Math.ceil(cjk * 0.8 + ascii / 4.0);
    }

    private void append(String conversationId, AnalysisExecutionStep step) {
        AnalysisTrace trace = traces.computeIfAbsent(conversationId, id -> {
            AnalysisTrace created = new AnalysisTrace();
            created.setConversationId(id);
            created.setStartedAt(System.currentTimeMillis());
            return created;
        });
        trace.getSteps().add(step);
        trace.setUpdatedAt(System.currentTimeMillis());
    }

    private void touch(String conversationId) {
        if (conversationId != null && traces.containsKey(conversationId)) {
            traces.get(conversationId).setUpdatedAt(System.currentTimeMillis());
        }
    }

    public class TraceScope implements AutoCloseable {
        private final String previous;

        private TraceScope(String previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (previous == null) {
                currentConversationId.remove();
            } else {
                currentConversationId.set(previous);
            }
        }
    }
}
