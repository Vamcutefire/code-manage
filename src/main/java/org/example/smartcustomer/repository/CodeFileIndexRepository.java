package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.CodeFileIndex;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CodeFileIndexRepository extends JpaRepository<CodeFileIndex, String> {

    Optional<CodeFileIndex> findByClassName(String className);

    List<CodeFileIndex> findByFileNameContaining(String fileName);

    List<CodeFileIndex> findByPackageName(String packageName);

    List<CodeFileIndex> findByFileType(String fileType);

    List<CodeFileIndex> findByStatus(CodeFileIndex.IndexStatus status);

    @Query("SELECT c FROM CodeFileIndex c WHERE c.className LIKE %:keyword% OR c.fileName LIKE %:keyword%")
    List<CodeFileIndex> searchByKeyword(String keyword);

    @Query("SELECT c FROM CodeFileIndex c WHERE c.methodList LIKE %:methodName%")
    List<CodeFileIndex> searchByMethodName(String methodName);
}