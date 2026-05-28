package org.example.smartcustomer.entity;

import javax.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "operation_flow", indexes = {
    @Index(name = "idx_operation_name", columnList = "operation_name"),
    @Index(name = "idx_document", columnList = "document_id")
})
public class OperationFlow {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "operation_name", length = 100, nullable = false)
    private String operationName;

    @Column(columnDefinition = "JSON")
    private String keywords;

    @Column(length = 100)
    private String system;

    @Column(name = "steps_json", columnDefinition = "JSON")
    private String stepsJson;

    @Column(name = "api_list_json", columnDefinition = "JSON")
    private String apiListJson;

    @Column(name = "document_id", length = 64)
    private String documentId;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private FlowStatus status = FlowStatus.ACTIVE;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public enum FlowStatus {
        ACTIVE, INACTIVE
    }
}