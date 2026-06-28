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
@Table(name = "tool_registry")
public class ToolRegistry {

    @Id
    @Column(length = 64)
    private String id;

    @Column(length = 100, nullable = false, unique = true)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(name = "param_names", columnDefinition = "JSON")
    private String paramNames;

    @Enumerated(EnumType.STRING)
    @Column(name = "tool_type", length = 30, nullable = false)
    private ToolType toolType;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", length = 10)
    private RiskLevel riskLevel = RiskLevel.LOW;

    @Column
    private Boolean enabled = true;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public enum ToolType {
        LOG_QUERY, DATABASE, SERVICE_CONTROL, CONFIG_MANAGE, JIRA, LOCAL_CODE, API
    }

    public enum RiskLevel {
        LOW, MEDIUM, HIGH
    }
}