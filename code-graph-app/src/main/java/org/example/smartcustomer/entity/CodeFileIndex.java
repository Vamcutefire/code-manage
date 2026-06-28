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
@Table(name = "code_file_index", indexes = {
    @Index(name = "idx_class_name", columnList = "class_name"),
    @Index(name = "idx_file_path", columnList = "file_path"),
    @Index(name = "idx_package", columnList = "package_name")
})
public class CodeFileIndex {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "file_path", length = 500, nullable = false)
    private String filePath;

    @Column(name = "file_name", length = 200, nullable = false)
    private String fileName;

    @Column(name = "file_type", length = 50)
    private String fileType;

    @Column(name = "package_name", length = 200)
    private String packageName;

    @Column(name = "class_name", length = 200)
    private String className;

    @Column(name = "method_list", columnDefinition = "JSON")
    private String methodList;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column
    private Long size;

    @Column(name = "last_modified")
    private LocalDateTime lastModified;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private IndexStatus status = IndexStatus.ACTIVE;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public enum IndexStatus {
        ACTIVE, DELETED
    }
}