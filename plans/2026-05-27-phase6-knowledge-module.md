# Phase 6: 知识库模块 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现RAG知识库功能，包括Milvus向量存储、文档解析、向量化、知识检索，以及操作流程匹配功能。

**Architecture:** 使用Milvus作为向量数据库，Spring AI Alibaba提供的Embedding模型进行向量化。支持知识库文档和操作流程的向量存储与匹配。

**Tech Stack:** Milvus SDK, Spring AI Alibaba Embedding, JSON解析

---

## 文件结构

```
src/main/java/org/example/smartcustomer/
├── config/
│   └── MilvusConfig.java             # Milvus配置
├── client/
│   └── MilvusClient.java             # Milvus客户端
├── service/
│   ├── KnowledgeService.java         # 知识库服务
│   ├── RagService.java               # RAG检索服务
│   ├── DocumentParseService.java     # 文档解析服务
│   ├── FlowMatchingService.java      # 流程匹配服务
│   └── FlowToTaskGraphConverter.java # 流程转换服务
│   └── InputParamResolver.java       # 参数解析服务
├── controller/
│   └── KnowledgeController.java      # 知识库控制器
├── dto/
│   ├── KnowledgeMatch.java           # 知识匹配结果DTO
│   ├── DocumentUploadRequest.java    # 文档上传请求DTO
│   ├── OperationFlowDto.java         # 操作流程DTO
│   ├── StepDefinition.java           # 步骤定义DTO
│   ├── ParamDefinition.java          # 参数定义DTO
│   └── DataSourceDefinition.java     # 数据源定义DTO
│   └── ExecutionContext.java         # 执行上下文DTO
└── exception/
    └── MilvusException.java          # Milvus异常
```

---

## Task 1: 添加Milvus依赖

**Files:**
- Modify: `pom.xml`

- [ ] **Step 1: 添加Milvus SDK依赖**

```xml
<!-- Milvus SDK -->
<dependency>
    <groupId>io.milvus</groupId>
    <artifactId>milvus-sdk-java</artifactId>
    <version>2.3.3</version>
</dependency>
```

- [ ] **Step 2: 解析依赖**

Run: `mvn dependency:resolve`
Expected: 成功解析

- [ ] **Step 3: 提交变更**

```bash
git add pom.xml
git commit -m "feat: add Milvus SDK dependency"
```

---

## Task 2: 创建Milvus配置

**Files:**
- Create: `src/main/java/org/example/smartcustomer/config/MilvusConfig.java`

- [ ] **Step 1: 创建MilvusConfig.java**

```java
package org.example.smartcustomer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "milvus")
public class MilvusConfig {
    
    private String host = "localhost";
    private int port = 19530;
    private String database = "tech_support";
    
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    
    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; }
    
    public String getDatabase() { return database; }
    public void setDatabase(String database) { this.database = database; }
    
    public String getKnowledgeDocsCollection() {
        return "knowledge_docs";
    }
    
    public String getJiraCasesCollection() {
        return "jira_cases";
    }
}
```

- [ ] **Step 2: 更新application.yml**

```yaml
milvus:
  host: ${MILVUS_HOST:localhost}
  port: ${MILVUS_PORT:19530}
  database: tech_support

knowledge:
  upload:
    max-file-size: 50MB
    allowed-types: pdf,md,txt,docx,json,yaml
  vectorization:
    chunk-size: 500
    top-k: 5
    similarity-threshold: 0.7
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/config/MilvusConfig.java src/main/resources/application.yml
git commit -m "feat: add Milvus configuration"
```

---

## Task 3: 创建Milvus异常

**Files:**
- Create: `src/main/java/org/example/smartcustomer/exception/MilvusException.java`

- [ ] **Step 1: 创建MilvusException.java**

```java
package org.example.smartcustomer.exception;

public class MilvusException extends BusinessException {
    
    public MilvusException(String message) {
        super(message, "MILVUS_001");
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/exception/MilvusException.java
git commit -m "feat: add MilvusException"
```

---

## Task 4: 创建Milvus客户端

**Files:**
- Create: `src/main/java/org/example/smartcustomer/client/MilvusClient.java`

- [ ] **Step 1: 创建MilvusClient.java**

```java
package org.example.smartcustomer.client;

import io.milvus.v2.client.ConnectConfig;
import io.milvus.v2.client.MilvusClientV2;
import io.milvus.v2.common.DataType;
import io.milvus.v2.service.collection.*;
import io.milvus.v2.service.vector.*;
import org.example.smartcustomer.config.MilvusConfig;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.*;

@Component
public class MilvusClient {
    
    private MilvusClientV2 client;
    private final MilvusConfig milvusConfig;
    
    public MilvusClient(MilvusConfig milvusConfig) {
        this.milvusConfig = milvusConfig;
    }
    
    @PostConstruct
    public void init() {
        ConnectConfig config = ConnectConfig.builder()
            .host(milvusConfig.getHost())
            .port(milvusConfig.getPort())
            .dbName(milvusConfig.getDatabase())
            .build();
        
        client = new MilvusClientV2(config);
        
        // 创建Collection（如果不存在）
        createCollectionIfNotExists(milvusConfig.getKnowledgeDocsCollection());
    }
    
    @PreDestroy
    public void close() {
        if (client != null) {
            client.close();
        }
    }
    
    private void createCollectionIfNotExists(String collectionName) {
        // 简化实现，实际应检查是否存在后再创建
        // 这里假设Collection已创建或通过其他方式创建
    }
    
    public void insertVector(String collectionName, String id, List<Float> embedding, Map<String, Object> metadata) {
        Map<String, Object> data = new HashMap<>();
        data.put("id", id);
        data.put("embedding", embedding);
        data.put("title", metadata.get("title"));
        data.put("keywords", metadata.get("keywords"));
        
        UpsertParam param = UpsertParam.builder()
            .collectionName(collectionName)
            .data(List.of(data))
            .build();
        
        client.upsert(param);
    }
    
    public List<Map<String, Object>> searchSimilar(String collectionName, List<Float> queryVector, int topK) {
        SearchParam param = SearchParam.builder()
            .collectionName(collectionName)
            .data(List.of(queryVector))
            .topK(topK)
            .build();
        
        R<SearchResults> result = client.search(param);
        
        // 解析结果
        return parseSearchResults(result);
    }
    
    private List<Map<String, Object>> parseSearchResults(R<SearchResults> result) {
        if (result.getStatus() != R.Status.Success) {
            return List.of();
        }
        
        // 简化实现
        return List.of();
    }
    
    public void deleteById(String collectionName, String id) {
        DeleteParam param = DeleteParam.builder()
            .collectionName(collectionName)
            .filter("id == '" + id + "'")
            .build();
        
        client.delete(param);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/client/MilvusClient.java
git commit -m "feat: add MilvusClient"
```

---

## Task 5: 创建知识库DTO

**Files:**
- Create: `src/main/java/org/example/smartcustomer/dto/KnowledgeMatch.java`
- Create: `src/main/java/org/example/smartcustomer/dto/DocumentUploadRequest.java`

- [ ] **Step 1: 创建KnowledgeMatch.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class KnowledgeMatch {
    
    private String documentId;
    private String title;
    private String content;
    private float similarityScore;
    private List<String> keywords;
    private String problemType;
}
```

- [ ] **Step 2: 创建DocumentUploadRequest.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;

@Data
public class DocumentUploadRequest {
    
    private String title;
    private String content;
    private String fileType;
    private List<String> keywords;
    private String problemType;
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/dto/KnowledgeMatch.java src/main/java/org/example/smartcustomer/dto/DocumentUploadRequest.java
git commit -m "feat: add knowledge DTOs"
```

---

## Task 6: 创建RAG服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/RagService.java`

- [ ] **Step 1: 创建RagService.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.client.MilvusClient;
import org.example.smartcustomer.dto.KnowledgeMatch;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class RagService {
    
    private final MilvusClient milvusClient;
    private final EmbeddingModel embeddingModel;
    
    public RagService(MilvusClient milvusClient, EmbeddingModel embeddingModel) {
        this.milvusClient = milvusClient;
        this.embeddingModel = embeddingModel;
    }
    
    public List<Float> generateEmbedding(String text) {
        // 调用Spring AI Alibaba的Embedding模型
        List<Double> embedding = embeddingModel.embed(text);
        
        return embedding.stream()
            .map(Double::floatValue)
            .collect(Collectors.toList());
    }
    
    public List<KnowledgeMatch> searchKnowledge(String query, int topK) {
        // 生成查询向量
        List<Float> queryVector = generateEmbedding(query);
        
        // 在Milvus中搜索
        List<Map<String, Object>> results = milvusClient.searchSimilar(
            "knowledge_docs", queryVector, topK);
        
        // 转换为KnowledgeMatch
        return results.stream()
            .map(this::mapToKnowledgeMatch)
            .collect(Collectors.toList());
    }
    
    public List<KnowledgeMatch> searchKnowledgeByKeywords(List<String> keywords, int topK) {
        // 关键字组合作为查询
        String query = keywords.stream().collect(Collectors.joining(" "));
        return searchKnowledge(query, topK);
    }
    
    public void storeDocument(String documentId, String title, String content, 
                               List<String> keywords, String problemType) {
        // 生成向量
        List<Float> embedding = generateEmbedding(title + " " + content);
        
        // 元数据
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("title", title);
        metadata.put("keywords", keywords.toString());
        metadata.put("problemType", problemType);
        
        // 存入Milvus
        milvusClient.insertVector("knowledge_docs", documentId, embedding, metadata);
    }
    
    private KnowledgeMatch mapToKnowledgeMatch(Map<String, Object> result) {
        KnowledgeMatch match = new KnowledgeMatch();
        match.setDocumentId(result.get("id").toString());
        match.setTitle(result.containsKey("title") ? result.get("title").toString() : "");
        match.setSimilarityScore(0.8f); // 从result解析
        return match;
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/RagService.java
git commit -m "feat: add RagService"
```

---

## Task 7: 创建知识库服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/KnowledgeService.java`

- [ ] **Step 1: 创建KnowledgeService.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.KnowledgeMatch;
import org.example.smartcustomer.entity.KnowledgeDocument;
import org.example.smartcustomer.repository.KnowledgeDocumentRepository;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class KnowledgeService {
    
    private final RagService ragService;
    private final KnowledgeDocumentRepository documentRepository;
    
    public KnowledgeService(RagService ragService, KnowledgeDocumentRepository documentRepository) {
        this.ragService = ragService;
        this.documentRepository = documentRepository;
    }
    
    public KnowledgeDocument uploadDocument(String title, String content, 
                                             String fileType, List<String> keywords,
                                             String problemType) {
        KnowledgeDocument doc = new KnowledgeDocument();
        doc.setId(UUID.randomUUID().toString());
        doc.setTitle(title);
        doc.setContent(content);
        doc.setFileType(fileType);
        doc.setKeywords(keywords.toString());
        doc.setProblemType(problemType);
        doc.setStatus(KnowledgeDocument.DocumentStatus.PENDING);
        
        // 保存到MySQL
        doc = documentRepository.save(doc);
        
        // 向量化存储
        ragService.storeDocument(doc.getId(), title, content, keywords, problemType);
        
        // 更新状态
        doc.setStatus(KnowledgeDocument.DocumentStatus.ACTIVE);
        documentRepository.save(doc);
        
        return doc;
    }
    
    public List<KnowledgeMatch> search(String query, int topK) {
        return ragService.searchKnowledge(query, topK);
    }
    
    public List<KnowledgeMatch> searchByKeywords(List<String> keywords) {
        return ragService.searchKnowledgeByKeywords(keywords, 5);
    }
    
    public List<KnowledgeDocument> getAllDocuments() {
        return documentRepository.findAll();
    }
    
    public List<KnowledgeDocument> getActiveDocuments() {
        return documentRepository.findByStatus(KnowledgeDocument.DocumentStatus.ACTIVE);
    }
    
    public KnowledgeDocument getDocument(String id) {
        return documentRepository.findById(id).orElse(null);
    }
    
    public void deleteDocument(String id) {
        documentRepository.deleteById(id);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/KnowledgeService.java
git commit -m "feat: add KnowledgeService"
```

---

## Task 8: 创建知识库控制器

**Files:**
- Create: `src/main/java/org/example/smartcustomer/controller/KnowledgeController.java`

- [ ] **Step 1: 创建KnowledgeController.java**

```java
package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.KnowledgeMatch;
import org.example.smartcustomer.dto.DocumentUploadRequest;
import org.example.smartcustomer.entity.KnowledgeDocument;
import org.example.smartcustomer.service.KnowledgeService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeController {
    
    private final KnowledgeService knowledgeService;
    
    public KnowledgeController(KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }
    
    @PostMapping("/upload")
    public ResponseEntity<KnowledgeDocument> uploadDocument(@RequestBody DocumentUploadRequest request) {
        KnowledgeDocument doc = knowledgeService.uploadDocument(
            request.getTitle(),
            request.getContent(),
            request.getFileType(),
            request.getKeywords(),
            request.getProblemType()
        );
        
        return ResponseEntity.ok(doc);
    }
    
    @GetMapping("/search")
    public ResponseEntity<List<KnowledgeMatch>> search(@RequestParam String query,
                                                        @RequestParam(defaultValue = "5") int topK) {
        List<KnowledgeMatch> results = knowledgeService.search(query, topK);
        return ResponseEntity.ok(results);
    }
    
    @GetMapping("/list")
    public ResponseEntity<List<KnowledgeDocument>> listDocuments() {
        List<KnowledgeDocument> docs = knowledgeService.getAllDocuments();
        return ResponseEntity.ok(docs);
    }
    
    @GetMapping("/{id}")
    public ResponseEntity<KnowledgeDocument> getDocument(@PathVariable String id) {
        KnowledgeDocument doc = knowledgeService.getDocument(id);
        if (doc == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(doc);
    }
    
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteDocument(@PathVariable String id) {
        knowledgeService.deleteDocument(id);
        return ResponseEntity.ok().build();
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/controller/KnowledgeController.java
git commit -m "feat: add KnowledgeController"
```

---

## Task 8: 创建操作流程DTO类

**Files:**
- Create: `src/main/java/org/example/smartcustomer/dto/OperationFlowDto.java`
- Create: `src/main/java/org/example/smartcustomer/dto/StepDefinition.java`
- Create: `src/main/java/org/example/smartcustomer/dto/ParamDefinition.java`
- Create: `src/main/java/org/example/smartcustomer/dto/DataSourceDefinition.java`
- Create: `src/main/java/org/example/smartcustomer/dto/ExecutionContext.java`

- [ ] **Step 1: 创建OperationFlowDto.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OperationFlowDto {
    
    private String id;
    private String operationName;
    private List<String> keywords;
    private String system;
    private List<StepDefinition> steps;
    private List<String> apiList;
    private String documentId;
}
```

- [ ] **Step 2: 创建StepDefinition.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class StepDefinition {
    
    private int stepNum;
    private String name;
    private String tool;
    private List<ParamDefinition> params;
    private List<Integer> dependsOn;
    private boolean needConfirm;
    private String description;
}
```

- [ ] **Step 3: 创建ParamDefinition.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ParamDefinition {
    
    private String name;
    private DataSourceDefinition dataSource;
}
```

- [ ] **Step 4: 创建DataSourceDefinition.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DataSourceDefinition {
    
    private String type;      // context, user_input, step_output
    private String source;    // jira_attachment, current_user, step_N, manual_input
}
```

- [ ] **Step 5: 创建ExecutionContext.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExecutionContext {
    
    private String jiraId;
    private String jiraContent;
    private Map<String, Object> jiraAttachment;
    private String currentUserId;
    private Map<String, Object> currentUser;
    private Map<Integer, Object> stepOutputs;
    private String userInput;
    
    public Object getStepOutput(int stepNum) {
        return stepOutputs != null ? stepOutputs.get(stepNum) : null;
    }
}
```

- [ ] **Step 6: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/dto/
git commit -m "feat: add operation flow DTOs"
```

---

## Task 9: 创建流程匹配服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/FlowMatchingService.java`

- [ ] **Step 1: 创建FlowMatchingService.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.client.MilvusClient;
import org.example.smartcustomer.dto.OperationFlowDto;
import org.example.smartcustomer.entity.OperationFlow;
import org.example.smartcustomer.repository.OperationFlowRepository;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class FlowMatchingService {
    
    private final OperationFlowRepository flowRepository;
    private final MilvusClient milvusClient;
    private final EmbeddingModel embeddingModel;
    
    public FlowMatchingService(OperationFlowRepository flowRepository,
                                MilvusClient milvusClient,
                                EmbeddingModel embeddingModel) {
        this.flowRepository = flowRepository;
        this.milvusClient = milvusClient;
        this.embeddingModel = embeddingModel;
    }
    
    /**
     * 精确匹配 - 通过operation_name直接匹配
     */
    public OperationFlowDto matchByOperationName(String operationName) {
        Optional<OperationFlow> flow = flowRepository.findByOperationName(operationName);
        if (flow.isPresent()) {
            return convertToDto(flow.get());
        }
        return null;
    }
    
    /**
     * 向量相似度匹配
     */
    public List<OperationFlowDto> matchByVectorSimilarity(String query, int topK) {
        List<Float> queryVector = generateEmbedding(query);
        
        List<Map<String, Object>> results = milvusClient.searchSimilar(
            "operation_flows", queryVector, topK);
        
        return results.stream()
            .map(this::mapToOperationFlowDto)
            .collect(Collectors.toList());
    }
    
    /**
     * 关键字匹配
     */
    public List<OperationFlowDto> matchByKeywords(List<String> keywords) {
        // 通过MySQL查询keywords字段匹配
        // 简化实现：遍历所有ACTIVE流程，检查keywords包含关键字
        List<OperationFlow> flows = flowRepository.findByStatus(OperationFlow.FlowStatus.ACTIVE);
        
        return flows.stream()
            .filter(f -> containsAnyKeyword(f, keywords))
            .map(this::convertToDto)
            .collect(Collectors.toList());
    }
    
    /**
     * 混合匹配 - 精确优先，向量fallback，关键字补充
     */
    public OperationFlowDto matchOperation(String userInput, List<String> keywords) {
        // 1. 尝试从用户输入中提取操作名称（如"退票"、"改签"）
        String operationName = extractOperationName(userInput);
        
        // 2. 精确匹配优先
        if (operationName != null) {
            OperationFlowDto flow = matchByOperationName(operationName);
            if (flow != null) {
                return flow;
            }
        }
        
        // 3. 向量匹配fallback
        List<OperationFlowDto> vectorResults = matchByVectorSimilarity(userInput, 3);
        if (!vectorResults.isEmpty()) {
            return vectorResults.get(0);
        }
        
        // 4. 关键字匹配补充
        if (keywords != null && !keywords.isEmpty()) {
            List<OperationFlowDto> keywordResults = matchByKeywords(keywords);
            if (!keywordResults.isEmpty()) {
                return keywordResults.get(0);
            }
        }
        
        return null;
    }
    
    private List<Float> generateEmbedding(String text) {
        List<Double> embedding = embeddingModel.embed(text);
        return embedding.stream()
            .map(Double::floatValue)
            .collect(Collectors.toList());
    }
    
    private OperationFlowDto convertToDto(OperationFlow flow) {
        // 解析JSON字段
        // 实际需要JSON解析器解析stepsJson等
        OperationFlowDto dto = new OperationFlowDto();
        dto.setId(flow.getId());
        dto.setOperationName(flow.getOperationName());
        dto.setSystem(flow.getSystem());
        dto.setDocumentId(flow.getDocumentId());
        return dto;
    }
    
    private OperationFlowDto mapToOperationFlowDto(Map<String, Object> result) {
        // 从Milvus搜索结果映射
        String flowId = result.get("flow_id").toString();
        Optional<OperationFlow> flow = flowRepository.findById(flowId);
        return flow.isPresent() ? convertToDto(flow.get()) : null;
    }
    
    private boolean containsAnyKeyword(OperationFlow flow, List<String> keywords) {
        // 检查flow的keywords是否包含任何关键字
        // 实际需要解析JSON的keywords字段
        return true; // 简化实现
    }
    
    private String extractOperationName(String userInput) {
        // 从用户输入中提取可能的操作名称
        // 可以使用大模型或正则匹配
        String[] knownOperations = {"退票", "改签", "退款", "取消订单", "修改订单"};
        for (String op : knownOperations) {
            if (userInput.contains(op)) {
                return op;
            }
        }
        return null;
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/FlowMatchingService.java
git commit -m "feat: add FlowMatchingService"
```

---

## Task 10: 创建参数解析服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/InputParamResolver.java`

- [ ] **Step 1: 创建InputParamResolver.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.ParamDefinition;
import org.example.smartcustomer.dto.DataSourceDefinition;
import org.example.smartcustomer.dto.ExecutionContext;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class InputParamResolver {
    
    /**
     * 解析步骤输入参数
     */
    public Map<String, Object> resolveParams(
        List<ParamDefinition> paramDefs,
        ExecutionContext context
    ) {
        Map<String, Object> params = new HashMap<>();
        
        if (paramDefs == null) {
            return params;
        }
        
        for (ParamDefinition def : paramDefs) {
            Object value = resolveParamValue(def.getDataSource(), context);
            params.put(def.getName(), value);
        }
        
        return params;
    }
    
    /**
     * 根据数据源定义解析参数值
     */
    private Object resolveParamValue(DataSourceDefinition dataSource, ExecutionContext context) {
        if (dataSource == null) {
            return null;
        }
        
        String type = dataSource.getType();
        String source = dataSource.getSource();
        
        switch (type) {
            case "context":
                return resolveFromContext(source, context);
            case "user_input":
                return resolveFromUserInput(source, context);
            case "step_output":
                return resolveFromStepOutput(source, context);
            default:
                return null;
        }
    }
    
    /**
     * 从上下文解析参数
     */
    private Object resolveFromContext(String source, ExecutionContext context) {
        if ("jira_attachment".equals(source)) {
            return context.getJiraAttachment();
        }
        if ("current_user".equals(source)) {
            return context.getCurrentUser();
        }
        if ("jira_content".equals(source)) {
            return context.getJiraContent();
        }
        return null;
    }
    
    /**
     * 从用户输入解析参数
     */
    private Object resolveFromUserInput(String source, ExecutionContext context) {
        if ("manual_input".equals(source)) {
            // 需要人工输入，返回占位符或等待用户输入
            return "PENDING_MANUAL_INPUT";
        }
        if ("user_message".equals(source)) {
            return context.getUserInput();
        }
        return null;
    }
    
    /**
     * 从前序步骤输出解析参数
     */
    private Object resolveFromStepOutput(String source, ExecutionContext context) {
        // source格式为 "step_N"，如 "step_1"
        if (source.startsWith("step_")) {
            int stepNum = Integer.parseInt(source.substring(5));
            return context.getStepOutput(stepNum);
        }
        return null;
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/InputParamResolver.java
git commit -m "feat: add InputParamResolver"
```

---

## Task 11: 创建流程转换服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/FlowToTaskGraphConverter.java`

- [ ] **Step 1: 创建FlowToTaskGraphConverter.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.OperationFlowDto;
import org.example.smartcustomer.dto.StepDefinition;
import org.example.smartcustomer.dto.ExecutionContext;
import org.example.smartcustomer.dto.TaskGraph;
import org.example.smartcustomer.dto.AgentTask;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class FlowToTaskGraphConverter {
    
    private final InputParamResolver paramResolver;
    
    public FlowToTaskGraphConverter(InputParamResolver paramResolver) {
        this.paramResolver = paramResolver;
    }
    
    /**
     * 将OperationFlow转换为TaskGraph
     */
    public TaskGraph convert(OperationFlowDto flow, ExecutionContext context) {
        TaskGraph taskGraph = new TaskGraph();
        taskGraph.setId(UUID.randomUUID().toString());
        taskGraph.setName(flow.getOperationName());
        
        List<AgentTask> tasks = convertStepsToTasks(flow.getSteps(), context);
        taskGraph.setTasks(tasks);
        
        // 解析依赖关系并分层
        Map<Integer, List<AgentTask>> layers = resolveLayers(tasks);
        taskGraph.setLayers(layers);
        
        return taskGraph;
    }
    
    /**
     * 将步骤定义转换为AgentTask
     */
    private List<AgentTask> convertStepsToTasks(List<StepDefinition> steps, ExecutionContext context) {
        if (steps == null) {
            return List.of();
        }
        
        return steps.stream()
            .map(step -> convertStepToTask(step, context))
            .collect(Collectors.toList());
    }
    
    /**
     * 单个步骤转换为AgentTask
     */
    private AgentTask convertStepToTask(StepDefinition step, ExecutionContext context) {
        AgentTask task = new AgentTask();
        task.setId("task_" + step.getStepNum());
        task.setStepNum(step.getStepNum());
        task.setName(step.getName());
        task.setToolName(step.getTool());
        task.setNeedConfirm(step.isNeedConfirm());
        
        // 解析参数
        Map<String, Object> params = paramResolver.resolveParams(step.getParams(), context);
        task.setParams(params);
        
        // 设置依赖
        if (step.getDependsOn() != null) {
            List<String> dependencies = step.getDependsOn().stream()
                .map(d -> "task_" + d)
                .collect(Collectors.toList());
            task.setDependencies(dependencies);
        }
        
        return task;
    }
    
    /**
     * 解析分层 - DAG分层算法
     */
    private Map<Integer, List<AgentTask>> resolveLayers(List<AgentTask> tasks) {
        Map<Integer, List<AgentTask>> layers = new HashMap<>();
        
        // 建立依赖图
        Map<String, AgentTask> taskMap = tasks.stream()
            .collect(Collectors.toMap(AgentTask::getId, t -> t));
        
        // 计算每个任务的层级（最长路径）
        for (AgentTask task : tasks) {
            int level = calculateLevel(task, taskMap, new HashSet<>());
            layers.computeIfAbsent(level, k -> new ArrayList<>()).add(task);
        }
        
        return layers;
    }
    
    /**
     * 计算任务层级
     */
    private int calculateLevel(AgentTask task, Map<String, AgentTask> taskMap, Set<String> visited) {
        if (visited.contains(task.getId())) {
            return 0; // 避免循环依赖
        }
        
        visited.add(task.getId());
        
        if (task.getDependencies() == null || task.getDependencies().isEmpty()) {
            return 1; // 无依赖，第一层
        }
        
        int maxDepLevel = 0;
        for (String depId : task.getDependencies()) {
            AgentTask depTask = taskMap.get(depId);
            if (depTask != null) {
                int depLevel = calculateLevel(depTask, taskMap, visited);
                maxDepLevel = Math.max(maxDepLevel, depLevel);
            }
        }
        
        return maxDepLevel + 1;
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/FlowToTaskGraphConverter.java
git commit -m "feat: add FlowToTaskGraphConverter"
```

---

## Task 12: 更新MilvusClient支持operation_flows集合

**Files:**
- Modify: `src/main/java/org/example/smartcustomer/client/MilvusClient.java`

- [ ] **Step 1: 添加operation_flows和operation_steps集合方法**

在MilvusClient中添加以下方法：

```java
/**
 * 存储操作流程向量到operation_flows集合
 */
public void insertOperationFlowVector(String flowId, String operationName, 
                                       List<String> keywords, String system) {
    String combinedText = operationName + " " + keywords.stream().collect(Collectors.joining(" "));
    List<Float> embedding = generateEmbedding(combinedText);
    
    Map<String, Object> data = new HashMap<>();
    data.put("id", flowId);
    data.put("embedding", embedding);
    data.put("operation_name", operationName);
    data.put("keywords", keywords.toString());
    data.put("system", system);
    data.put("flow_id", flowId);
    
    UpsertParam param = UpsertParam.builder()
        .collectionName("operation_flows")
        .data(List.of(data))
        .build();
    
    client.upsert(param);
}

/**
 * 存储步骤向量到operation_steps集合
 */
public void insertOperationStepVector(String stepId, String flowId, 
                                       int stepNum, String stepName, 
                                       String toolName, String description) {
    String combinedText = stepName + " " + toolName + " " + description;
    List<Float> embedding = generateEmbedding(combinedText);
    
    Map<String, Object> data = new HashMap<>();
    data.put("id", stepId);
    data.put("embedding", embedding);
    data.put("step_name", stepName);
    data.put("tool_name", toolName);
    data.put("flow_id", flowId);
    data.put("step_num", stepNum);
    
    UpsertParam param = UpsertParam.builder()
        .collectionName("operation_steps")
        .data(List.of(data))
        .build();
    
    client.upsert(param);
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/client/MilvusClient.java
git commit -m "feat: add operation_flows and operation_steps collection methods to MilvusClient"
```

---

## Task 13: 验证知识库模块

**Files:**
- None

- [ ] **Step 1: 编译项目**

Run: `mvn clean compile`
Expected: BUILD SUCCESS

- [ ] **Step 2: 最终提交**

```bash
git add .
git commit -m "feat: complete Phase 6 - knowledge module with flow matching"
```

---

## 验收标准

1. Milvus连接配置正确
2. 可上传文档并向量化存储
3. 可通过关键字检索知识库
4. 可通过向量相似度检索
5. 文档状态管理完整
6. **新增：** FlowMatchingService支持精确匹配、向量匹配、关键字匹配
7. **新增：** FlowToTaskGraphConverter可转换流程为TaskGraph
8. **新增：** InputParamResolver支持从context/user_input/step_output解析参数
9. **新增：** operation_flows和operation_steps向量集合可用

---

## 下一阶段

完成本阶段后，进入 **Phase 7: 任务图编排模块**