package org.example.smartcustomer.entity;

import lombok.Data;
import javax.persistence.*;
import java.math.BigDecimal;
import java.sql.Timestamp;

@Entity
@Table(name = "business_glossary")
@Data
public class BusinessGlossary {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String systemCode;
    private String term;
    @Column(columnDefinition = "TEXT") private String meaning;
    @Column(columnDefinition = "TEXT") private String aliases;
    @Column(columnDefinition = "TEXT") private String evidence;
    private BigDecimal confidence;
    private String source;
    private String status;
    private Timestamp createdAt;
    private Timestamp updatedAt;
}
