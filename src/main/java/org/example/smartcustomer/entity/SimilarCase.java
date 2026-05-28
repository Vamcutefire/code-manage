package org.example.smartcustomer.entity;

import javax.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "similar_case", indexes = {
    @Index(name = "idx_source", columnList = "source_jira_id"),
    @Index(name = "idx_similar", columnList = "similar_jira_id")
})
public class SimilarCase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "source_jira_id", length = 50, nullable = false)
    private String sourceJiraId;

    @Column(name = "similar_jira_id", length = 50, nullable = false)
    private String similarJiraId;

    @Column(name = "similarity_score", precision = 5, scale = 4)
    private BigDecimal similarityScore;

    @Column(name = "matched_tags", columnDefinition = "JSON")
    private String matchedTags;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}