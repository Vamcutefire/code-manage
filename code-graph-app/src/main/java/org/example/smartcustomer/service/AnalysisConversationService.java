package org.example.smartcustomer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.entity.Conversation;
import org.example.smartcustomer.entity.Message;
import org.example.smartcustomer.repository.ConversationRepository;
import org.example.smartcustomer.repository.MessageRepository;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AnalysisConversationService {

    private static final String DEFAULT_USER_ID = "anonymous";

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AnalysisConversationService(ConversationRepository conversationRepository,
                                       MessageRepository messageRepository) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }

    public String recordEntryPointQuestion(String conversationId, String question) {
        String resolvedId = ensureConversation(conversationId, titleFrom(question));
        saveMessage(resolvedId, Message.MessageRole.USER, question, Message.MessageType.INTENT,
            metadata("entry-points", null));
        return resolvedId;
    }

    public String recordSelectedEntryPoint(String conversationId, String methodLabel, String question) {
        String resolvedId = ensureConversation(conversationId, titleFrom(question));
        saveMessage(resolvedId, Message.MessageRole.USER, "选择入口方法: " + methodLabel,
            Message.MessageType.INTENT, metadata("select-entry-point", methodLabel));
        return resolvedId;
    }

    public String recordUserFacts(String conversationId, Map<String, String> facts) {
        String resolvedId = ensureConversation(conversationId, "代码分析会话");
        String summary = facts == null || facts.isEmpty()
            ? "未提供可确认的分析条件"
            : facts.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining(", "));
        saveMessage(resolvedId, Message.MessageRole.USER,
            "批量补充分析条件: " + summary,
            Message.MessageType.INTENT,
            metadata("user-facts", summary));
        return resolvedId;
    }

    public void recordAnalysisResult(String conversationId, String methodLabel, String analysis) {
        if (conversationId == null || conversationId.isEmpty() || analysis == null || analysis.isEmpty()) {
            return;
        }
        saveMessage(conversationId, Message.MessageRole.ASSISTANT, analysis, Message.MessageType.TEXT,
            metadata("deep-analysis-result", methodLabel));
    }

    private String ensureConversation(String conversationId, String title) {
        if (conversationId != null && !conversationId.isEmpty()
            && conversationRepository.findById(conversationId).isPresent()) {
            return conversationId;
        }

        Conversation conversation = new Conversation();
        conversation.setId(conversationId != null && !conversationId.isEmpty()
            ? conversationId : UUID.randomUUID().toString());
        conversation.setUserId(DEFAULT_USER_ID);
        conversation.setTitle(title);
        conversation.setStatus(Conversation.ConversationStatus.ACTIVE);
        return conversationRepository.save(conversation).getId();
    }

    private void saveMessage(String conversationId, Message.MessageRole role, String content,
                             Message.MessageType messageType, String metadata) {
        Message message = new Message();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content == null ? "" : content);
        message.setMessageType(messageType);
        message.setMetadata(metadata);
        messageRepository.save(message);
    }

    private String metadata(String phase, String methodLabel) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("module", "analysis-conversation");
            data.put("phase", phase);
            if (methodLabel != null) data.put("methodLabel", methodLabel);
            data.put("llmContextIncluded", false);
            return objectMapper.writeValueAsString(data);
        } catch (Exception e) {
            log.warn("构建对话消息元数据失败: {}", e.getMessage());
            return "{\"module\":\"analysis-conversation\",\"phase\":\"" + phase
                + "\",\"llmContextIncluded\":false}";
        }
    }

    private String titleFrom(String question) {
        if (question == null || question.trim().isEmpty()) {
            return "代码分析会话";
        }
        String trimmed = question.trim();
        return trimmed.substring(0, Math.min(60, trimmed.length()));
    }
}
