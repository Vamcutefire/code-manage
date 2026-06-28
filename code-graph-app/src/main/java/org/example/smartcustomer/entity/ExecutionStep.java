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
@Table(name = "execution_step")
public class ExecutionStep {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "document_id", length = 64, nullable = false)
    private String documentId;

    @Column(name = "step_id", length = 20)
    private String stepId;

    @Column(name = "section_title", length = 200)
    private String sectionTitle;

    @Column(length = 500)
    private String action;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_type", length = 30, nullable = false)
    private OperationType operationType;

    @Column(name = "tool_name", length = 100)
    private String toolName;

    @Column(columnDefinition = "JSON")
    private String params;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", length = 10)
    private RiskLevel riskLevel = RiskLevel.LOW;

    @Column(name = "need_confirm")
    private Boolean needConfirm = false;

    @Column(name = "auto_execute")
    private Boolean autoExecute = false;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(name = "original_text", columnDefinition = "TEXT")
    private String originalText;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public enum OperationType {
        MANUAL_PAGE, API_CALL, COMMAND_EXEC, MANUAL_DECISION
    }

    public enum RiskLevel {
        LOW, MEDIUM, HIGH
    }
}