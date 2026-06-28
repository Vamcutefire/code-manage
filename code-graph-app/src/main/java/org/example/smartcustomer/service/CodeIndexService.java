package org.example.smartcustomer.service;

import org.example.smartcustomer.client.LocalCodeClient;
import org.example.smartcustomer.dto.CodeFileInfo;
import org.example.smartcustomer.entity.CodeFileIndex;
import org.example.smartcustomer.repository.CodeFileIndexRepository;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class CodeIndexService {

    private final LocalCodeClient localCodeClient;
    private final CodeFileIndexRepository indexRepository;

    public CodeIndexService(LocalCodeClient localCodeClient, CodeFileIndexRepository indexRepository) {
        this.localCodeClient = localCodeClient;
        this.indexRepository = indexRepository;
    }

    public void refreshIndex() {
        List<String> filePaths = localCodeClient.scanCodeFiles();

        for (String filePath : filePaths) {
            try {
                updateFileIndex(filePath);
            } catch (Exception e) {
                // Skip files that can't be parsed
            }
        }

        cleanupDeletedFiles(filePaths);
    }

    private void updateFileIndex(String filePath) {
        CodeFileInfo fileInfo = localCodeClient.parseJavaFile(filePath);

        if (fileInfo.getClassName() == null) {
            return;
        }

        Optional<CodeFileIndex> existing = indexRepository.findByClassName(fileInfo.getClassName());

        CodeFileIndex index;
        if (existing.isPresent()) {
            index = existing.get();
        } else {
            index = new CodeFileIndex();
            index.setId(UUID.randomUUID().toString());
        }

        index.setFilePath(fileInfo.getFilePath());
        index.setFileName(fileInfo.getFileName());
        index.setFileType(fileInfo.getFileType());
        index.setPackageName(fileInfo.getPackageName());
        index.setClassName(fileInfo.getClassName());
        index.setMethodList(fileInfo.getMethods() != null ? fileInfo.getMethods().toString() : "");
        index.setStatus(CodeFileIndex.IndexStatus.ACTIVE);

        indexRepository.save(index);
    }

    private void cleanupDeletedFiles(List<String> activeFilePaths) {
        List<CodeFileIndex> allIndexes = indexRepository.findByStatus(CodeFileIndex.IndexStatus.ACTIVE);
        Set<String> activeSet = new HashSet<>(activeFilePaths);

        for (CodeFileIndex index : allIndexes) {
            if (!activeSet.contains(index.getFilePath())) {
                index.setStatus(CodeFileIndex.IndexStatus.DELETED);
                indexRepository.save(index);
            }
        }
    }

    public List<CodeFileIndex> searchFiles(String keyword) {
        return indexRepository.searchByKeyword(keyword);
    }

    public CodeFileIndex findClassFile(String className) {
        return indexRepository.findByClassName(className).orElse(null);
    }
}