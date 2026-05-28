package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.ExecutionHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ExecutionHistoryRepository extends JpaRepository<ExecutionHistory, String> {

    List<ExecutionHistory> findByConversationId(String conversationId);

    List<ExecutionHistory> findByJiraId(String jiraId);

    List<ExecutionHistory> findByStatus(ExecutionHistory.ExecutionStatus status);
}