package org.example.smartcustomer.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.config.AiConfig;
import org.example.smartcustomer.exception.AIModelException;
import org.example.smartcustomer.service.analysis.trace.AnalysisTraceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * OpenAI 兼容 API 客户端（公司自建服务 https://openai.tuniu.com）。
 *
 * 使用 WebClient（异步非阻塞）。
 *
 * 接口路径遵循 OpenAI 规范：
 *  - POST /v1/chat/completions
 *  - POST /v1/embeddings
 */
@Slf4j
@Component
public class DashScopeClient {

    private final AiConfig aiConfig;
    private final WebClient webClient;
    private final AnalysisTraceService analysisTraceService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public DashScopeClient(AiConfig aiConfig, AnalysisTraceService analysisTraceService) {
        this.aiConfig = aiConfig;
        this.analysisTraceService = analysisTraceService;
        this.webClient = buildWebClient(aiConfig);
    }

    public DashScopeClient(AiConfig aiConfig) {
        this.aiConfig = aiConfig;
        this.analysisTraceService = null;
        this.webClient = buildWebClient(aiConfig);
    }

    private WebClient buildWebClient(AiConfig aiConfig) {
        return WebClient.builder()
            .baseUrl(aiConfig.getBaseUrl())
            .codecs(configurer -> configurer.defaultCodecs().maxInMemorySize(16 * 1024 * 1024))
            .defaultHeader("Authorization", "Bearer " + aiConfig.getApiKey())
            .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
            .build();
    }

    /**
     * 批量生成向量。
     * OpenAI 接口：POST /v1/embeddings
     */
    public List<List<Float>> embed(List<String> texts) {
        long started = System.currentTimeMillis();
        try {
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", aiConfig.getEmbeddingModel());
            body.put("encoding_format", "float");
            ArrayNode inputNode = body.putArray("input");
            for (String t : texts) {
                inputNode.add(t);
            }

            String resp = webClient.post()
                .uri("/v1/embeddings")
                .bodyValue(body.toString())
                .retrieve()
                .onStatus(status -> status.is4xxClientError() || status.is5xxServerError(),
                    response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("[no body]")
                        .flatMap(bodyText -> Mono.error(new RuntimeException(
                            "Embedding API " + response.statusCode() + ": " + bodyText))))
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(aiConfig.getTimeoutSeconds()))
                .block();

            JsonNode root = objectMapper.readTree(resp);
            JsonNode data = root.path("data");
            int n = data.size();
            List<List<Float>> ordered = new ArrayList<>(n);
            for (int i = 0; i < n; i++) ordered.add(null);
            for (JsonNode d : data) {
                int idx = d.path("index").asInt(0);
                List<Float> vec = new ArrayList<>();
                for (JsonNode v : d.path("embedding")) {
                    vec.add((float) v.asDouble());
                }
                ordered.set(idx, vec);
            }
            log.info("embedding 完成 | 耗时: {}ms | 文本数: {} | 维度: {}",
                System.currentTimeMillis() - started, texts.size(),
                ordered.isEmpty() ? 0 : ordered.get(0).size());
            return ordered;
        } catch (Exception ex) {
            log.error("embedding 调用失败 | 耗时: {}ms | 文本数: {} | 错误: {}",
                System.currentTimeMillis() - started, texts.size(), ex.getMessage());
            throw new AIModelException("Embedding 调用失败: " + ex.getMessage());
        }
    }

    /** 单条文本向量化 */
    public List<Float> embed(String text) {
        return embed(List.of(text)).get(0);
    }

    /**
     * 同步对话。
     * OpenAI 接口：POST /v1/chat/completions
     */
    public String chat(String prompt) {
        return chat("", prompt);
    }

    public String chat(String system, String user) {
        return chatWithUsage(system, user).getContent();
    }

    public LlmResponse chatWithUsage(String system, String user) {
        long started = System.currentTimeMillis();
        try {
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", aiConfig.getChatModel());
            body.put("stream", false);
            buildMessages(body, system, user);

            String resp = webClient.post()
                .uri("/v1/chat/completions")
                .bodyValue(body.toString())
                .retrieve()
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(aiConfig.getTimeoutSeconds()))
                .block();

            JsonNode root = objectMapper.readTree(resp);
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            LlmResponse response = buildLlmResponse(root, content, system, user);
            long elapsed = System.currentTimeMillis() - started;
            log.info("LLM chat 完成 | 耗时: {}ms | model={} | tokens: {}→{} (总{}) | 响应长度: {}",
                elapsed, aiConfig.getChatModel(),
                response.getInputTokens(), response.getOutputTokens(), response.getTotalTokens(),
                content.length());
            recordLlm(response, system, user, elapsed);
            return response;
        } catch (Exception ex) {
            log.error("LLM chat 失败 | 耗时: {}ms | 错误: {}", System.currentTimeMillis() - started, ex.getMessage());
            throw new AIModelException("Chat 调用失败: " + ex.getMessage());
        }
    }

    /**
     * 流式对话。
     */
    public Flux<String> chatStream(String prompt) {
        return chatStream("", prompt);
    }

    public Flux<String> chatStream(String system, String user) {
        try {
            long started = System.currentTimeMillis();
            String conversationId = analysisTraceService == null ? null : analysisTraceService.currentConversationId();
            StringBuilder output = new StringBuilder();
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", aiConfig.getChatModel());
            body.put("stream", true);
            buildMessages(body, system, user);

            return webClient.post()
                .uri("/v1/chat/completions")
                .bodyValue(body.toString())
                .retrieve()
                .bodyToFlux(String.class)
                .timeout(Duration.ofSeconds(aiConfig.getTimeoutSeconds()))
                .flatMapIterable(DashScopeClient::extractChatStreamContents)
                .doOnNext(output::append)
                .onErrorResume(e -> {
                    log.error("chatStream 失败: {}", e.getMessage());
                    return Mono.just("[ERROR] " + e.getMessage());
                })
                .doFinally(signal -> recordLlmStream(conversationId, system, user, output.toString(),
                    System.currentTimeMillis() - started));
        } catch (Exception ex) {
            log.error("chatStream 构造失败: {}", ex.getMessage());
            return Flux.error(new AIModelException("ChatStream 构造失败: " + ex.getMessage()));
        }
    }

    private LlmResponse buildLlmResponse(JsonNode root, String content, String system, String user) {
        JsonNode usage = root.path("usage");
        LlmResponse response = new LlmResponse();
        response.setContent(content);
        response.setModelName(root.path("model").asText(aiConfig.getChatModel()));
        if (usage.isMissingNode() || usage.isNull()) {
            response.setInputTokens(estimateTokens(system, user));
            response.setOutputTokens(estimateTokens(content));
            response.setTotalTokens(response.getInputTokens() + response.getOutputTokens());
            response.setEstimatedTokens(true);
        } else {
            response.setInputTokens(usage.path("prompt_tokens").asInt(estimateTokens(system, user)));
            response.setOutputTokens(usage.path("completion_tokens").asInt(estimateTokens(content)));
            response.setTotalTokens(usage.path("total_tokens").asInt(response.getInputTokens() + response.getOutputTokens()));
            response.setEstimatedTokens(!usage.has("prompt_tokens") || !usage.has("completion_tokens"));
        }
        return response;
    }

    private void recordLlm(LlmResponse response, String system, String user, long durationMs) {
        if (analysisTraceService == null || response == null) {
            return;
        }
        analysisTraceService.recordLlmCall(response.getModelName(), joinPrompt(system, user), response.getContent(),
            response.getInputTokens(), response.getOutputTokens(), response.getTotalTokens(),
            response.isEstimatedTokens(), durationMs);
    }

    private void recordLlmStream(String conversationId, String system, String user, String output, long durationMs) {
        if (analysisTraceService == null) {
            return;
        }
        analysisTraceService.recordLlmCall(conversationId, aiConfig.getChatModel(), joinPrompt(system, user), output,
            null, null, null, true, durationMs);
    }

    private int estimateTokens(String... texts) {
        if (analysisTraceService == null) {
            int length = 0;
            for (String text : texts) {
                length += text == null ? 0 : text.length();
            }
            return (int) Math.ceil(length / 3.0);
        }
        return analysisTraceService.estimateTokens(joinPrompt(texts));
    }

    private String joinPrompt(String... texts) {
        StringBuilder sb = new StringBuilder();
        for (String text : texts) {
            if (text != null && !text.isBlank()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(text);
            }
        }
        return sb.toString();
    }

    private ArrayNode buildMessages(ObjectNode body, String system, String user) {
        ArrayNode messages = body.putArray("messages");
        if (system != null && !system.isBlank()) {
            ObjectNode systemMsg = messages.addObject();
            systemMsg.put("role", "system");
            systemMsg.put("content", system);
        }
        ObjectNode userMsg = messages.addObject();
        userMsg.put("role", "user");
        userMsg.put("content", user == null ? "" : user);
        return messages;
    }

    static List<String> extractChatStreamContents(String chunk) {
        List<String> contents = new ArrayList<>();
        if (chunk == null || chunk.isBlank()) {
            return contents;
        }

        for (String rawLine : chunk.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("data:")) {
                line = line.substring(5).trim();
            }
            if (line.isEmpty() || "[DONE]".equals(line)) {
                continue;
            }
            try {
                JsonNode node = new ObjectMapper().readTree(line);
                String delta = node.path("choices").path(0)
                    .path("delta").path("content").asText("");
                if (!delta.isEmpty()) {
                    contents.add(delta);
                }
            } catch (Exception ignored) {
                // Ignore malformed SSE fragments; later chunks may contain complete data lines.
            }
        }
        return contents;
    }

    @lombok.Data
    public static class LlmResponse {
        private String content;
        private String modelName;
        private int inputTokens;
        private int outputTokens;
        private int totalTokens;
        private boolean estimatedTokens;
    }
}
