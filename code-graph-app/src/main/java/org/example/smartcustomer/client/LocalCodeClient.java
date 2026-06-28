package org.example.smartcustomer.client;

import org.example.smartcustomer.config.LocalCodeConfig;
import org.example.smartcustomer.dto.CodeFileInfo;
import org.example.smartcustomer.dto.CodeSearchResult;
import org.example.smartcustomer.dto.MethodAnalysis;
import org.example.smartcustomer.exception.LocalCodeAccessException;
import org.springframework.stereotype.Component;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

@Component
public class LocalCodeClient {

    private final LocalCodeConfig localCodeConfig;

    public LocalCodeClient(LocalCodeConfig localCodeConfig) {
        this.localCodeConfig = localCodeConfig;
    }

    public String readFileContent(String relativePath) {
        Path fullPath = Paths.get(localCodeConfig.getBasePath(), relativePath);

        try {
            return Files.readString(fullPath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new LocalCodeAccessException(relativePath, e.getMessage());
        }
    }

    public List<CodeSearchResult> grepCode(String keyword, List<String> filePaths) {
        List<CodeSearchResult> results = new ArrayList<>();

        for (String filePath : filePaths) {
            try {
                String content = readFileContent(filePath);
                String[] lines = content.split("\n");

                for (int i = 0; i < lines.length; i++) {
                    if (lines[i].contains(keyword)) {
                        CodeSearchResult result = new CodeSearchResult();
                        result.setFilePath(filePath);
                        result.setLineNumber(i + 1);
                        result.setMatchedContent(lines[i].trim());
                        result.setContextBefore(i > 0 ? lines[i - 1].trim() : "");
                        result.setContextAfter(i < lines.length - 1 ? lines[i + 1].trim() : "");
                        results.add(result);
                    }
                }
            } catch (LocalCodeAccessException e) {
                // Skip files that can't be read
            }
        }

        return results;
    }

    public CodeFileInfo parseJavaFile(String filePath) {
        String content = readFileContent(filePath);
        CodeFileInfo info = new CodeFileInfo();
        info.setFilePath(filePath);

        String fileName = Paths.get(filePath).getFileName().toString();
        info.setFileName(fileName);
        info.setFileType("java");

        Pattern packagePattern = Pattern.compile("package\\s+([a-zA-Z0-9_.]+);");
        Matcher packageMatcher = packagePattern.matcher(content);
        if (packageMatcher.find()) {
            info.setPackageName(packageMatcher.group(1));
        }

        Pattern classPattern = Pattern.compile("(?:public|private|protected)?\\s*(?:class|interface|enum)\\s+([A-Za-z][A-Za-z0-9_]*)");
        Matcher classMatcher = classPattern.matcher(content);
        if (classMatcher.find()) {
            info.setClassName(classMatcher.group(1));
        }

        List<String> methods = extractMethods(content);
        info.setMethods(methods);

        return info;
    }

    private List<String> extractMethods(String content) {
        Pattern methodPattern = Pattern.compile(
            "(?:public|private|protected)?\\s*(?:static)?\\s*[A-Za-z0-9_<>,\\[\\]]+\\s+([a-zA-z][a-zA-Z0-9_]*)\\s*\\([^)]*\\)"
        );

        Matcher matcher = methodPattern.matcher(content);
        List<String> methods = new ArrayList<>();

        while (matcher.find()) {
            methods.add(matcher.group(1));
        }

        return methods;
    }

    public MethodAnalysis analyzeMethod(String filePath, String methodName) {
        String content = readFileContent(filePath);
        String[] lines = content.split("\n");

        Pattern methodPattern = Pattern.compile(
            "(?:public|private|protected)?\\s*(?:static)?\\s*[A-Za-z0-9_<>,\\[\\]]+\\s+" + methodName + "\\s*\\([^)]*\\)\\s*(?:throws[^{]*)?\\{"
        );

        for (int i = 0; i < lines.length; i++) {
            Matcher matcher = methodPattern.matcher(lines[i]);
            if (matcher.find()) {
                MethodAnalysis analysis = new MethodAnalysis();
                analysis.setFilePath(filePath);
                analysis.setMethodName(methodName);
                analysis.setStartLine(i + 1);
                analysis.setMethodSignature(lines[i].trim());

                int braceCount = 0;
                StringBuilder methodBody = new StringBuilder();
                int startIdx = i;

                for (int j = i; j < lines.length; j++) {
                    methodBody.append(lines[j]).append("\n");

                    braceCount += countBraces(lines[j]);
                    if (braceCount == 0 && j > startIdx) {
                        analysis.setEndLine(j + 1);
                        analysis.setMethodBody(methodBody.toString());
                        break;
                    }
                }

                analysis.setCalledMethods(extractCalledMethods(analysis.getMethodBody()));
                return analysis;
            }
        }

        return null;
    }

    private int countBraces(String line) {
        int count = 0;
        for (char c : line.toCharArray()) {
            if (c == '{') count++;
            else if (c == '}') count--;
        }
        return count;
    }

    private List<String> extractCalledMethods(String methodBody) {
        Pattern callPattern = Pattern.compile("\\b([a-zA-z][a-zA-Z0-9_]*)\\s*\\(");
        Matcher matcher = callPattern.matcher(methodBody);
        List<String> called = new ArrayList<>();

        Set<String> keywords = Set.of("if", "for", "while", "switch", "catch", "new");

        while (matcher.find()) {
            String name = matcher.group(1);
            if (!keywords.contains(name)) {
                called.add(name);
            }
        }

        return called;
    }

    public List<String> scanCodeFiles() {
        if (localCodeConfig.getBasePath() == null || localCodeConfig.getBasePath().isEmpty()) {
            return List.of();
        }

        Path basePath = Paths.get(localCodeConfig.getBasePath());

        if (!Files.exists(basePath)) {
            return List.of();
        }

        try {
            return Files.walk(basePath)
                .filter(Files::isRegularFile)
                .filter(p -> isCodeFile(p.toString()))
                .map(p -> basePath.relativize(p).toString())
                .collect(Collectors.toList());
        } catch (IOException e) {
            throw new LocalCodeAccessException("扫描代码目录失败: " + e.getMessage());
        }
    }

    private boolean isCodeFile(String path) {
        int lastDot = path.lastIndexOf('.');
        if (lastDot < 0) return false;
        String ext = path.substring(lastDot + 1);
        return localCodeConfig.getFileExtensions().contains(ext);
    }
}