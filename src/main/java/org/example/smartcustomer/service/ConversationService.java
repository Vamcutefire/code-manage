package org.example.smartcustomer.service;

import org.example.smartcustomer.entity.Conversation;
import org.example.smartcustomer.entity.Message;
import org.example.smartcustomer.repository.ConversationRepository;
import org.example.smartcustomer.repository.MessageRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class ConversationService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;

    public ConversationService(ConversationRepository conversationRepository,
                                MessageRepository messageRepository) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }

    /**
     * 创建新会话
     */
    public Conversation createConversation(String userId, String jiraId, String title) {
        Conversation conversation = new Conversation();
        conversation.setId(UUID.randomUUID().toString());
        conversation.setUserId(userId);
        conversation.setJiraId(jiraId);
        conversation.setTitle(title);
        conversation.setStatus(Conversation.ConversationStatus.ACTIVE);
        return conversationRepository.save(conversation);
    }

    /**
     * 获取用户的会话列表
     */
    public List<Conversation> getUserConversations(String userId) {
        return conversationRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    /**
     * 获取会话详情
     */
    public Conversation getConversation(String conversationId) {
        return conversationRepository.findById(conversationId).orElse(null);
    }

    /**
     * 根据Jira ID查找会话
     */
    public Conversation findByJiraId(String jiraId) {
        return conversationRepository.findByJiraId(jiraId).orElse(null);
    }

    /**
     * 添加消息到会话
     */
    public Message addMessage(String conversationId, Message.MessageRole role,
                               String content, Message.MessageType messageType) {
        Message message = new Message();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setMessageType(messageType);
        return messageRepository.save(message);
    }

    /**
     * 获取会话的所有消息
     */
    public List<Message> getConversationMessages(String conversationId) {
        return messageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId);
    }

    /**
     * 更新会话状态
     */
    public void updateStatus(String conversationId, Conversation.ConversationStatus status) {
        Conversation conversation = getConversation(conversationId);
        if (conversation != null) {
            conversation.setStatus(status);
            conversationRepository.save(conversation);
        }
    }
}