package org.example.smartcustomer.entity;

import lombok.Data;
import javax.persistence.*;
import java.sql.Timestamp;

@Entity
@Table(name = "intent_dict")
@Data
public class IntentDict {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String systemCode;
    private String intent;
    private String intentType;
    private String scope;
    @Column(columnDefinition = "TEXT") private String synonyms;
    @Column(columnDefinition = "TEXT") private String keywords;
    @Column(columnDefinition = "JSON") private String entryPoints;
    @Column(columnDefinition = "TEXT") private String relatedTables;
    @Column(columnDefinition = "TEXT") private String relatedConfigs;
    @Column(columnDefinition = "TEXT") private String intentTags;
    @Column(columnDefinition = "TEXT") private String riskSignals;
    private String source;
    private String reviewStatus;
    private Timestamp createdAt;
    private Timestamp updatedAt;
}
