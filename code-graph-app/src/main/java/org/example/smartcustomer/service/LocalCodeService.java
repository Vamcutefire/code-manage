package org.example.smartcustomer.service;

import org.example.smartcustomer.client.LocalCodeClient;
import org.example.smartcustomer.dto.CodeFileInfo;
import org.example.smartcustomer.dto.CodeSearchResult;
import org.example.smartcustomer.dto.MethodAnalysis;
import org.example.smartcustomer.entity.CodeFileIndex;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class LocalCodeService {

    private final LocalCodeClient localCodeClient;
    private final CodeIndexService codeIndexService;

    public LocalCodeService(LocalCodeClient localCodeClient, CodeIndexService codeIndexService) {
        this.localCodeClient = localCodeClient;
        this.codeIndexService = codeIndexService;
    }

    public CodeFileInfo findClassFile(String className) {
        CodeFileIndex index = codeIndexService.findClassFile(className);

        if (index == null) {
            return null;
        }

        CodeFileInfo info = new CodeFileInfo();
        info.setId(index.getId());
        info.setFilePath(index.getFilePath());
        info.setFileName(index.getFileName());
        info.setFileType(index.getFileType());
        info.setPackageName(index.getPackageName());
        info.setClassName(index.getClassName());

        return info;
    }

    public String readFileContent(String filePath) {
        return localCodeClient.readFileContent(filePath);
    }

    public List<CodeSearchResult> searchCodeKeyword(String keyword) {
        List<CodeFileIndex> relatedFiles = codeIndexService.searchFiles(keyword);

        List<String> filePaths = relatedFiles.stream()
            .map(CodeFileIndex::getFilePath)
            .collect(Collectors.toList());

        return localCodeClient.grepCode(keyword, filePaths);
    }

    public MethodAnalysis analyzeMethod(String className, String methodName) {
        CodeFileIndex index = codeIndexService.findClassFile(className);

        if (index == null) {
            return null;
        }

        MethodAnalysis analysis = localCodeClient.analyzeMethod(index.getFilePath(), methodName);

        if (analysis != null) {
            analysis.setClassName(className);
        }

        return analysis;
    }

    public String locateProblem(String className, String errorHint) {
        CodeFileIndex index = codeIndexService.findClassFile(className);

        if (index == null) {
            return "未找到类: " + className;
        }

        String content = localCodeClient.readFileContent(index.getFilePath());
        List<CodeSearchResult> matches = localCodeClient.grepCode(errorHint, List.of(index.getFilePath()));

        if (matches.isEmpty()) {
            return "在文件 " + index.getFilePath() + " 中未找到关键词: " + errorHint;
        }

        StringBuilder result = new StringBuilder();
        result.append("在类 ").append(className).append(" 中找到可能的问题位置:\n");

        for (CodeSearchResult match : matches) {
            result.append("  第 ").append(match.getLineNumber()).append(" 行: ")
                  .append(match.getMatchedContent()).append("\n");
        }

        return result.toString();
    }
}