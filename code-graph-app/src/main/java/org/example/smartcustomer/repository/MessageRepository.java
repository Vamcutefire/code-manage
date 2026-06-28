package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MessageRepository extends JpaRepository<Message, Long> {

    List<Message> findByConversationIdOrderByCreatedAtAsc(String conversationId);

    List<Message> findByConversationId(String conversationId);

    List<Message> findByConversationIdAndRole(String conversationId, Message.MessageRole role);
}