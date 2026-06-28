package org.example.smartcustomer.config;

import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * AI 模型配置（公司自建 DashScope 兼容服务）。
 * 通过 HTTP 直调，不依赖 Spring AI（Java 11 兼容）。
 */
@Configuration
@ConfigurationProperties(prefix = "ai.dashscope")
@Getter
public class AiConfig {
    private String baseUrl;
    private String apiKey;
    private String chatModel;
    private String embeddingModel;
    private int embeddingDimension = 1536;
    private int timeoutSeconds = 60;

    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public void setChatModel(String chatModel) { this.chatModel = chatModel; }
    public void setEmbeddingModel(String embeddingModel) { this.embeddingModel = embeddingModel; }
    public void setEmbeddingDimension(int embeddingDimension) { this.embeddingDimension = embeddingDimension; }
    public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
}
