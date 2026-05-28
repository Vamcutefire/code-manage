# Phase 5: 本地代码库模块 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现本地代码库索引功能，维护代码文件列表，支持用户输入类名/方法名查找并读取相关代码。

**Architecture:** 本地维护代码索引（MySQL存储），扫描指定目录下的代码文件，提取类名、方法名等信息，支持关键词搜索和代码分析。

**Tech Stack:** Java File API, MySQL索引, 正则表达式解析

---

## 文件结构

```
src/main/java/org/example/smartcustomer/
├── config/
│   └── LocalCodeConfig.java           # 本地代码库配置
├── client/
│   └── LocalCodeClient.java           # 本地代码库客户端
├── service/
│   └── LocalCodeService.java          # 本地代码库服务
│   └── CodeIndexService.java          # 代码索引服务
├── tools/
│   └── LocalCodeTools.java            # 本地代码库工具定义
├── entity/
│   └── CodeFileIndex.java             # 代码文件索引实体
├── repository/
│   └── CodeFileIndexRepository.java   # 代码文件索引Repository
├── dto/
│   ├── CodeFileInfo.java              # 代码文件信息DTO
│   ├── CodeSearchResult.java          # 代码搜索结果DTO
│   └── MethodAnalysis.java            # 方法分析结果DTO
└── exception/
    └── LocalCodeAccessException.java  # 本地代码库访问异常
```

---

## Task 1: 创建本地代码库配置

**Files:**
- Create: `src/main/java/org/example/smartcustomer/config/LocalCodeConfig.java`

- [ ] **Step 1: 创建LocalCodeConfig.java**

```java
package org.example.smartcustomer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
@ConfigurationProperties(prefix = "local-code")
public class LocalCodeConfig {
    
    private String basePath;
    private String indexFile = "code-index.json";
    private List<String> fileExtensions = List.of("java", "xml", "yml", "properties", "json");
    private boolean autoRefresh = true;
    private int refreshInterval = 3600;
    
    public String getBasePath() { return basePath; }
    public void setBasePath(String basePath) { this.basePath = basePath; }
    
    public String getIndexFile() { return indexFile; }
    public void setIndexFile(String indexFile) { this.indexFile = indexFile; }
    
    public List<String> getFileExtensions() { return fileExtensions; }
    public void setFileExtensions(List<String> fileExtensions) { this.fileExtensions = fileExtensions; }
    
    public boolean isAutoRefresh() { return autoRefresh; }
    public void setAutoRefresh(boolean autoRefresh) { this.autoRefresh = autoRefresh; }
    
    public int getRefreshInterval() { return refreshInterval; }
    public void setRefreshInterval(int refreshInterval) { this.refreshInterval = refreshInterval; }
}
```

- [ ] **Step 2: 更新application.yml**

```yaml
local-code:
  base-path: ${LOCAL_CODE_PATH:/path/to/code}
  index-file: code-index.json
  file-extensions: [java, xml, yml, properties, json]
  auto-refresh: true
  refresh-interval: 3600
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/config/LocalCodeConfig.java src/main/resources/application.yml
git commit -m "feat: add LocalCode configuration"
```

---

## Task 2: 创建代码文件索引实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/CodeFileIndex.java`
- Create: `src/main/java/org/example/smartcustomer/repository/CodeFileIndexRepository.java`

- [ ] **Step 1: 创建CodeFileIndex.java**

```java
package org.example.smartcustomer.entity;

import jakarta.persistence.*;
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
```

- [ ] **Step 2: 创建CodeFileIndexRepository.java**

```java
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
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/CodeFileIndex.java src/main/java/org/example/smartcustomer/repository/CodeFileIndexRepository.java
git commit -m "feat: add CodeFileIndex entity and repository"
```

---

## Task 3: 创建本地代码库DTO类

**Files:**
- Create: `src/main/java/org/example/smartcustomer/dto/CodeFileInfo.java`
- Create: `src/main/java/org/example/smartcustomer/dto/CodeSearchResult.java`
- Create: `src/main/java/org/example/smartcustomer/dto/MethodAnalysis.java`

- [ ] **Step 1: 创建CodeFileInfo.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CodeFileInfo {
    
    private String id;
    private String filePath;
    private String fileName;
    private String fileType;
    private String packageName;
    private String className;
    private List<String> methods;
    private long size;
    private String lastModified;
}
```

- [ ] **Step 2: 创建CodeSearchResult.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CodeSearchResult {
    
    private String filePath;
    private String fileName;
    private String className;
    private int lineNumber;
    private String matchedContent;
    private String contextBefore;   // 匹配内容前的上下文
    private String contextAfter;    // 匹配内容后的上下文
}
```

- [ ] **Step 3: 创建MethodAnalysis.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MethodAnalysis {
    
    private String className;
    private String methodName;
    private String filePath;
    private int startLine;
    private int endLine;
    private String methodSignature;
    private String methodBody;
    private List<String> parameters;
    private String returnType;
    private List<String> calledMethods;  // 方法内调用的其他方法
}
```

- [ ] **Step 4: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/dto/
git commit -m "feat: add local code DTOs"
```

---

## Task 4: 创建本地代码库访问异常

**Files:**
- Create: `src/main/java/org/example/smartcustomer/exception/LocalCodeAccessException.java`

- [ ] **Step 1: 创建LocalCodeAccessException.java**

```java
package org.example.smartcustomer.exception;

public class LocalCodeAccessException extends BusinessException {
    
    public LocalCodeAccessException(String message) {
        super(message, "LOCAL_CODE_001");
    }
    
    public LocalCodeAccessException(String filePath, String reason) {
        super("代码文件 " + filePath + " 访问失败: " + reason, "LOCAL_CODE_001");
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/exception/LocalCodeAccessException.java
git commit -m "feat: add LocalCodeAccessException"
```

---

## Task 5: 创建本地代码库客户端

**Files:**
- Create: `src/main/java/org/example/smartcustomer/client/LocalCodeClient.java`

- [ ] **Step 1: 创建LocalCodeClient.java**

```java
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
    
    /**
     * 读取文件内容
     */
    public String readFileContent(String relativePath) {
        Path fullPath = Paths.get(localCodeConfig.getBasePath(), relativePath);
        
        try {
            return Files.readString(fullPath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new LocalCodeAccessException(relativePath, e.getMessage());
        }
    }
    
    /**
     * 搜索代码关键词（grep式搜索）
     */
    public List<CodeSearchResult> grepCode(String keyword, List<String> filePaths) {
        List<CodeSearchResult> results = new ArrayList<>();
        
        for (String filePath : filePaths) {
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
        }
        
        return results;
    }
    
    /**
     * 解析Java文件提取类名和方法列表
     */
    public CodeFileInfo parseJavaFile(String filePath) {
        String content = readFileContent(filePath);
        CodeFileInfo info = new CodeFileInfo();
        info.setFilePath(filePath);
        
        // 提取文件名
        String fileName = Paths.get(filePath).getFileName().toString();
        info.setFileName(fileName);
        info.setFileType("java");
        
        // 提取包名
        Pattern packagePattern = Pattern.compile("package\\s+([a-zA-Z0-9_.]+);");
        Matcher packageMatcher = packagePattern.matcher(content);
        if (packageMatcher.find()) {
            info.setPackageName(packageMatcher.group(1));
        }
        
        // 提取类名
        Pattern classPattern = Pattern.compile("(?:public|private|protected)?\\s*(?:class|interface|enum)\\s+([A-Za-z][A-Za-z0-9_]*)");
        Matcher classMatcher = classPattern.matcher(content);
        if (classMatcher.find()) {
            info.setClassName(classMatcher.group(1));
        }
        
        // 提取方法列表
        List<String> methods = extractMethods(content);
        info.setMethods(methods);
        
        return info;
    }
    
    /**
     * 提取方法名列表
     */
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
    
    /**
     * 分析特定方法
     */
    public MethodAnalysis analyzeMethod(String filePath, String methodName) {
        String content = readFileContent(filePath);
        String[] lines = content.split("\n");
        
        // 查找方法定义位置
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
                
                // 提取方法体
                int braceCount = 0;
                StringBuilder methodBody = new StringBuilder();
                int startIdx = i;
                
                for (int j = i; j < lines.length; j++) {
                    String line = lines[j];
                    methodBody.append(line).append("\n");
                    
                    braceCount += countBraces(line);
                    if (braceCount == 0 && j > startIdx) {
                        analysis.setEndLine(j + 1);
                        analysis.setMethodBody(methodBody.toString());
                        break;
                    }
                }
                
                // 提取调用的方法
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
        
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!name.equals("if") && !name.equals("for") && !name.equals("while") && !name.equals("switch")) {
                called.add(name);
            }
        }
        
        return called;
    }
    
    /**
     * 扫描目录获取所有代码文件
     */
    public List<String> scanCodeFiles() {
        Path basePath = Paths.get(localCodeConfig.getBasePath());
        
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
        String ext = path.substring(path.lastIndexOf('.') + 1);
        return localCodeConfig.getFileExtensions().contains(ext);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/client/LocalCodeClient.java
git commit -m "feat: add LocalCodeClient"
```

---

## Task 6: 创建代码索引服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/CodeIndexService.java`

- [ ] **Step 1: 创建CodeIndexService.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.client.LocalCodeClient;
import org.example.smartcustomer.dto.CodeFileInfo;
import org.example.smartcustomer.entity.CodeFileIndex;
import org.example.smartcustomer.repository.CodeFileIndexRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class CodeIndexService {
    
    private final LocalCodeClient localCodeClient;
    private final CodeFileIndexRepository indexRepository;
    
    public CodeIndexService(LocalCodeClient localCodeClient, 
                              CodeFileIndexRepository indexRepository) {
        this.localCodeClient = localCodeClient;
        this.indexRepository = indexRepository;
    }
    
    /**
     * 初始化索引（启动时调用）
     */
    public void initIndex() {
        refreshIndex();
    }
    
    /**
     * 刷新索引
     */
    @Scheduled(fixedRate = 3600000)  // 每小时刷新
    public void refreshIndex() {
        // 1. 扫描所有代码文件
        List<String> filePaths = localCodeClient.scanCodeFiles();
        
        // 2. 解析每个文件并更新索引
        for (String filePath : filePaths) {
            try {
                updateFileIndex(filePath);
            } catch (Exception e) {
                // 记录错误，继续处理其他文件
            }
        }
        
        // 3. 清理已删除的文件索引
        cleanupDeletedFiles(filePaths);
    }
    
    /**
     * 更新单个文件的索引
     */
    private void updateFileIndex(String filePath) {
        CodeFileInfo fileInfo = localCodeClient.parseJavaFile(filePath);
        
        // 检查是否已存在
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
        index.setSize(fileInfo.getSize());
        index.setStatus(CodeFileIndex.IndexStatus.ACTIVE);
        
        indexRepository.save(index);
    }
    
    /**
     * 清理已删除文件的索引
     */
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
    
    /**
     * 搜索文件（按类名或文件名）
     */
    public List<CodeFileIndex> searchFiles(String keyword) {
        return indexRepository.searchByKeyword(keyword);
    }
    
    /**
     * 查找特定类的文件
     */
    public CodeFileIndex findClassFile(String className) {
        return indexRepository.findByClassName(className).orElse(null);
    }
    
    /**
     * 查找包含某方法的文件
     */
    public List<CodeFileIndex> findFilesWithMethod(String methodName) {
        return indexRepository.searchByMethodName(methodName);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/CodeIndexService.java
git commit -m "feat: add CodeIndexService"
```

---

## Task 7: 创建本地代码库服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/LocalCodeService.java`

- [ ] **Step 1: 创建LocalCodeService.java**

```java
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
    
    public LocalCodeService(LocalCodeClient localCodeClient, 
                              CodeIndexService codeIndexService) {
        this.localCodeClient = localCodeClient;
        this.codeIndexService = codeIndexService;
    }
    
    /**
     * 查找类文件
     */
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
        info.setSize(index.getSize() != null ? index.getSize() : 0);
        
        return info;
    }
    
    /**
     * 读取文件内容
     */
    public String readFileContent(String filePath) {
        return localCodeClient.readFileContent(filePath);
    }
    
    /**
     * 搜索代码关键词
     */
    public List<CodeSearchResult> searchCodeKeyword(String keyword) {
        // 1. 从索引中查找相关文件
        List<CodeFileIndex> relatedFiles = codeIndexService.searchFiles(keyword);
        
        // 2. 在这些文件中grep搜索
        List<String> filePaths = relatedFiles.stream()
            .map(CodeFileIndex::getFilePath)
            .collect(Collectors.toList());
        
        return localCodeClient.grepCode(keyword, filePaths);
    }
    
    /**
     * 分析方法代码
     */
    public MethodAnalysis analyzeMethod(String className, String methodName) {
        // 1. 查找类文件
        CodeFileIndex index = codeIndexService.findClassFile(className);
        
        if (index == null) {
            return null;
        }
        
        // 2. 分析方法
        MethodAnalysis analysis = localCodeClient.analyzeMethod(index.getFilePath(), methodName);
        
        if (analysis != null) {
            analysis.setClassName(className);
        }
        
        return analysis;
    }
    
    /**
     * 定位问题代码（结合错误信息）
     */
    public String locateProblem(String className, String errorHint) {
        // 1. 查找类文件
        CodeFileIndex index = codeIndexService.findClassFile(className);
        
        if (index == null) {
            return "未找到类: " + className;
        }
        
        // 2. 读取文件内容
        String content = localCodeClient.readFileContent(index.getFilePath());
        
        // 3. 根据错误提示定位可能的问题行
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
    
    /**
     * 分析代码并生成修复建议
     */
    public String analyzeProblemCode(String className, String methodName, String errorHint) {
        // 1. 查找类和方法
        MethodAnalysis analysis = analyzeMethod(className, methodName);
        
        if (analysis == null) {
            return "未找到方法: " + className + "." + methodName;
        }
        
        // 2. 构建分析结果
        StringBuilder result = new StringBuilder();
        result.append("代码分析结果:\n");
        result.append("文件: ").append(analysis.getFilePath()).append("\n");
        result.append("方法: ").append(analysis.getMethodSignature()).append("\n");
        result.append("位置: 第 ").append(analysis.getStartLine()).append(" - ")
              .append(analysis.getEndLine()).append(" 行\n\n");
        result.append("方法调用链:\n");
        
        for (String called : analysis.getCalledMethods()) {
            result.append("  - ").append(called).append("\n");
        }
        
        // 3. 如果有错误提示，结合分析
        if (errorHint != null && !errorHint.isEmpty()) {
            result.append("\n结合错误提示 '").append(errorHint).append("' 分析:\n");
            
            if (errorHint.contains("空指针") || errorHint.contains("NullPointerException")) {
                result.append("  建议检查: 方法内的对象引用是否可能为null\n");
            } else if (errorHint.contains("超时") || errorHint.contains("timeout")) {
                result.append("  建议检查: 网络调用或阻塞操作是否需要优化\n");
            }
        }
        
        return result.toString();
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/LocalCodeService.java
git commit -m "feat: add LocalCodeService"
```

---

## Task 8: 创建本地代码库工具定义

**Files:**
- Create: `src/main/java/org/example/smartcustomer/tools/LocalCodeTools.java`

- [ ] **Step 1: 创建LocalCodeTools.java**

```java
package org.example.smartcustomer.tools;

import org.example.smartcustomer.annotation.Tool;
import org.example.smartcustomer.dto.CodeFileInfo;
import org.example.smartcustomer.dto.CodeSearchResult;
import org.example.smartcustomer.dto.MethodAnalysis;
import org.example.smartcustomer.service.LocalCodeService;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class LocalCodeTools {
    
    private final LocalCodeService localCodeService;
    
    public LocalCodeTools(LocalCodeService localCodeService) {
        this.localCodeService = localCodeService;
    }
    
    @Tool(name = "findCodeFile", description = "查找代码文件（按类名）", 
          paramNames = {"className"})
    public CodeFileInfo findCodeFile(String className) {
        return localCodeService.findClassFile(className);
    }
    
    @Tool(name = "readCodeFile", description = "读取代码文件内容", 
          paramNames = {"filePath"})
    public String readCodeFile(String filePath) {
        return localCodeService.readFileContent(filePath);
    }
    
    @Tool(name = "searchCodeKeyword", description = "搜索代码关键词", 
          paramNames = {"keyword"})
    public List<CodeSearchResult> searchCodeKeyword(String keyword) {
        return localCodeService.searchCodeKeyword(keyword);
    }
    
    @Tool(name = "analyzeMethod", description = "分析方法代码", 
          paramNames = {"className", "methodName"})
    public MethodAnalysis analyzeMethod(String className, String methodName) {
        return localCodeService.analyzeMethod(className, methodName);
    }
    
    @Tool(name = "locateError", description = "定位错误代码位置", 
          paramNames = {"className", "errorHint"})
    public String locateError(String className, String errorHint) {
        return localCodeService.locateProblem(className, errorHint);
    }
    
    @Tool(name = "analyzeProblemCode", description = "分析问题代码并给出建议", 
          paramNames = {"className", "methodName", "errorHint"})
    public String analyzeProblemCode(String className, String methodName, String errorHint) {
        return localCodeService.analyzeProblemCode(className, methodName, errorHint);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/tools/LocalCodeTools.java
git commit -m "feat: add LocalCodeTools"
```

---

## Task 9: 验证本地代码库模块

**Files:**
- None

- [ ] **Step 1: 编译项目**

Run: `mvn clean compile`
Expected: BUILD SUCCESS

- [ ] **Step 2: 最终提交**

```bash
git add .
git commit -m "feat: complete Phase 5 - local code repository module"
```

---

## 验收标准

1. 本地代码库配置正确加载
2. 代码索引表创建并可用
3. 可查找类文件（findCodeFile）
4. 可读取文件内容（readCodeFile）
5. 可搜索代码关键词（searchCodeKeyword）
6. 可分析方法代码（analyzeMethod）
7. 可定位错误位置（locateError）
8. 索引定时刷新功能可用

---

## 下一阶段

完成本阶段后，进入 **Phase 6: 知识库模块**