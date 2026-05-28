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
@Table(name = "jira_labels",
       indexes = {@Index(name = "idx_jira", columnList = "jira_id")},
       uniqueConstraints = {@UniqueConstraint(columnNames = {"jira_id", "label"})})
public class JiraLabels {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "jira_id", length = 50, nullable = false)
    private String jiraId;

    @Column(length = 100, nullable = false)
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(name = "label_type", length = 30, nullable = false)
    private LabelType labelType;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public enum LabelType {
        PROBLEM_TYPE, ROOT_CAUSE, SOLUTION_TYPE, DIFFICULTY, TOOL
    }
}