package org.example.smartcustomer.entity;

import lombok.Data;
import javax.persistence.*;
import java.sql.Timestamp;

@Entity
@Table(name = "system_registry")
@Data
public class SystemRegistry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String systemCode;
    private String systemName;
    private String repoPath;
    @Column(columnDefinition = "TEXT") private String description;
    @Column(columnDefinition = "TEXT") private String aliases;
    @Column(columnDefinition = "TEXT") private String domains;
    private String owner;
    private String env;
    private String status;
    private Timestamp createdAt;
    private Timestamp updatedAt;
}
