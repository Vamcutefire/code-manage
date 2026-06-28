package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ConversationRepository extends JpaRepository<Conversation, String> {

    List<Conversation> findByUserId(String userId);

    List<Conversation> findByUserIdOrderByCreatedAtDesc(String userId);

    Optional<Conversation> findByJiraId(String jiraId);

    List<Conversation> findByStatus(Conversation.ConversationStatus status);
}