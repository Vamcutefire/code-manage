package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.ChatRequest;
import org.example.smartcustomer.dto.Intent;
import org.example.smartcustomer.entity.Conversation;
import org.example.smartcustomer.entity.Message;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.UUID;

@Service
public class ChatService {

    private final IntentAnalyzer intentAnalyzer;
    private final ConversationService conversationService;

    public ChatService(IntentAnalyzer intentAnalyzer, ConversationService conversationService) {
        this.intentAnalyzer = intentAnalyzer;
        this.conversationService = conversationService;
    }

    /**
     * 处理用户消息（流式响应）
     */
    public Flux<String> processMessageStream(ChatRequest request) {
        // 1. 分析意图
        Intent intent = intentAnalyzer.analyze(request.getMessage());

        // 2. 如果是新会话，创建会话
        String conversationId = request.getConversationId();
        if (conversationId == null || conversationId.isEmpty()) {
            Conversation conversation = conversationService.createConversation(
                request.getUserId(),
                intent.getJiraId(),
                generateTitle(request.getMessage(), intent)
            );
            conversationId = conversation.getId();
        }

        // 3. 保存用户消息
        conversationService.addMessage(conversationId, Message.MessageRole.USER,
            request.getMessage(), Message.MessageType.TEXT);

        // 4. 生成响应（模拟流式输出）
        return generateResponseStream(conversationId, intent);
    }

    /**
     * 生成流式响应
     */
    private Flux<String> generateResponseStream(String conversationId, Intent intent) {
        StringBuilder responseBuilder = new StringBuilder();

        // 构建响应内容
        String responseContent = buildResponseContent(intent);

        // 保存助手消息
        conversationService.addMessage(conversationId, Message.MessageRole.ASSISTANT,
            responseContent, Message.MessageType.TEXT);

        // 模拟流式输出（按字符分块）
        return Flux.interval(Duration.ofMillis(30))
            .take(responseContent.length())
            .map(i -> {
                char c = responseContent.charAt(i.intValue());
                responseBuilder.append(c);
                return formatSSEData(String.valueOf(c));
            })
            .concatWith(Flux.just(formatSSEComplete(conversationId, responseContent)));
    }

    /**
     * 构建响应内容
     */
    private String buildResponseContent(Intent intent) {
        StringBuilder sb = new StringBuilder();

        if (intent.isHasJiraId()) {
            sb.append("已识别到Jira单号: ").append(intent.getJiraId()).append("\n\n");

            if (intent.getOperationName() != null) {
                sb.append("操作类型: ").append(intent.getOperationName()).append("\n");
            }

            if (!intent.getKeywords().isEmpty()) {
                sb.append("问题关键词: ").append(intent.getKeywords()).append("\n");
            }

            sb.append("\n正在获取Jira单内容，准备生成解决方案...");
        } else {
            sb.append("已分析您的消息:\n");

            if (intent.isHasCodeReference()) {
                sb.append("- 代码引用: ").append(intent.getClassName());
                if (intent.getMethodName() != null) {
                    sb.append(".").append(intent.getMethodName()).append("()");
                }
                sb.append("\n");
            }

            if (!intent.getKeywords().isEmpty()) {
                sb.append("- 关键词: ").append(intent.getKeywords()).append("\n");
            }

            if (intent.getOperationName() != null) {
                sb.append("- 操作类型: ").append(intent.getOperationName()).append("\n");
            }

            sb.append("\n请提供Jira单号以便进一步处理，例如: PROJ-123");
        }

        return sb.toString();
    }

    /**
     * 生成会话标题
     */
    private String generateTitle(String message, Intent intent) {
        if (intent.isHasJiraId()) {
            return intent.getJiraId() + " - " +
                (intent.getOperationName() != null ? intent.getOperationName() : "技术支持");
        }
        return message.substring(0, Math.min(50, message.length()));
    }

    /**
     * 格式化SSE数据
     */
    private String formatSSEData(String data) {
        return "data: " + data.replace("\n", "\\n") + "\n\n";
    }

    /**
     * 格式化SSE完成消息
     */
    private String formatSSEComplete(String conversationId, String fullContent) {
        return "event: complete\ndata: " + conversationId + "\n\n";
    }
}