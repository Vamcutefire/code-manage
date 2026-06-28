package org.example.smartcustomer.service;

import org.example.smartcustomer.entity.Conversation;
import org.example.smartcustomer.entity.Message;
import org.example.smartcustomer.repository.ConversationRepository;
import org.example.smartcustomer.repository.MessageRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AnalysisConversationServiceTest {

    @Test
    void recordsEntryPointQuestionInConversationWithoutRequiringExistingId() {
        ConversationRepository conversationRepository = mock(ConversationRepository.class);
        MessageRepository messageRepository = mock(MessageRepository.class);
        AnalysisConversationService service = new AnalysisConversationService(conversationRepository, messageRepository);

        when(conversationRepository.save(any(Conversation.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String conversationId = service.recordEntryPointQuestion(null, "系统有哪些API端点");

        assertNotNull(conversationId);
        verify(conversationRepository).save(argThat(conversation ->
            conversationId.equals(conversation.getId())
                && "anonymous".equals(conversation.getUserId())
                && "系统有哪些API端点".equals(conversation.getTitle())
        ));
        verify(messageRepository).save(argThat(message ->
            conversationId.equals(message.getConversationId())
                && message.getRole() == Message.MessageRole.USER
                && "系统有哪些API端点".equals(message.getContent())
                && message.getMessageType() == Message.MessageType.INTENT
                && message.getMetadata().contains("\"phase\":\"entry-points\"")
        ));
    }

    @Test
    void recordsSelectedMethodAndAnalysisResultWithMetadata() {
        ConversationRepository conversationRepository = mock(ConversationRepository.class);
        MessageRepository messageRepository = mock(MessageRepository.class);
        AnalysisConversationService service = new AnalysisConversationService(conversationRepository, messageRepository);

        when(conversationRepository.findById("conv-1")).thenReturn(Optional.of(new Conversation()));
        when(messageRepository.save(any(Message.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.recordSelectedEntryPoint("conv-1", "com.example.Api#query()", "查余位");
        service.recordAnalysisResult("conv-1", "com.example.Api#query()", "分析结果正文");

        verify(messageRepository).save(argThat(message ->
            "conv-1".equals(message.getConversationId())
                && message.getRole() == Message.MessageRole.USER
                && message.getContent().contains("com.example.Api#query()")
                && message.getMetadata().contains("\"phase\":\"select-entry-point\"")
        ));
        verify(messageRepository).save(argThat(message ->
            "conv-1".equals(message.getConversationId())
                && message.getRole() == Message.MessageRole.ASSISTANT
                && "分析结果正文".equals(message.getContent())
                && message.getMetadata().contains("\"phase\":\"deep-analysis-result\"")
        ));
    }

    @Test
    void recordsUserFactsWithoutIncludingConversationInLlmContext() {
        ConversationRepository conversationRepository = mock(ConversationRepository.class);
        MessageRepository messageRepository = mock(MessageRepository.class);
        AnalysisConversationService service = new AnalysisConversationService(conversationRepository, messageRepository);

        when(conversationRepository.findById("conv-1")).thenReturn(Optional.of(new Conversation()));
        when(messageRepository.save(any(Message.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String conversationId = service.recordUserFacts("conv-1", Map.of("request.systemId", "123"));

        assertEquals("conv-1", conversationId);
        verify(messageRepository).save(argThat(message ->
            "conv-1".equals(message.getConversationId())
                && message.getContent().contains("request.systemId=123")
                && message.getMetadata().contains("\"phase\":\"user-facts\"")
                && message.getMetadata().contains("\"llmContextIncluded\":false")
        ));
    }
}
