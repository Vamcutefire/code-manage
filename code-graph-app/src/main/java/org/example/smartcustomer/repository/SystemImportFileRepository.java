package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.SystemImportFile;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SystemImportFileRepository extends JpaRepository<SystemImportFile, Long> {
    List<SystemImportFile> findBySystemCode(String systemCode);
    SystemImportFile findBySystemCodeAndFileType(String systemCode, String fileType);
    List<SystemImportFile> findByFileTypeAndFilePath(String fileType, String filePath);
}
