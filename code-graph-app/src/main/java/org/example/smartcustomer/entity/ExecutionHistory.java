package org.example.smartcustomer.entity;

import javax.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "execution_history", indexes = {
    @Index(name = "idx_conversation", columnList = "conversation_id"),
    @Index(name = "idx_jira", columnList = "jira_id")
})
public class ExecutionHistory {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "conversation_id", length = 64, nullable = false)
    private String conversationId;

    @Column(name = "jira_id", length = 50)
    private String jiraId;

    @Column(name = "task_graph_id", length = 64)
    private String taskGraphId;

    @Column(name = "step_id", length = 20)
    private String stepId;

    @Column(name = "tool_name", length = 100)
    private String toolName;

    @Column(columnDefinition = "JSON")
    private String params;

    @Column(columnDefinition = "JSON")
    private String result;

    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private ExecutionStatus status;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "execution_time")
    private Long executionTime;

    @Column(name = "executed_by", length = 64)
    private String executedBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public enum ExecutionStatus {
        PENDING, RUNNING, SUCCESS, FAILED, SKIPPED
    }
}