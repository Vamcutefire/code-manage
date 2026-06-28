package org.example.smartcustomer.entity;

import lombok.Data;
import javax.persistence.*;
import java.sql.Timestamp;

@Entity
@Table(name = "system_import_files")
@Data
public class SystemImportFile {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String systemCode;
    private String fileType;
    private String filePath;
    private String importStatus;  // imported / missing / failed
    private String storageTarget; // Neo4j / Qdrant / MySQL / 内存
    private Timestamp importedAt;
    private Timestamp createdAt;
    private Timestamp updatedAt;
}
