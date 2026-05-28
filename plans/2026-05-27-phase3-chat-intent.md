# Phase 3: 对话与意图识别模块 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现流式对话功能和意图识别，支持SSE实时输出，自动识别用户消息中的Jira单号、代码仓库地址和关键字。

**Architecture:** 使用Spring WebFlux实现SSE流式输出，意图识别采用正则匹配和大模型分析结合。

**Tech Stack:** Spring WebFlux, SSE, Spring AI Alibaba

---

## 文件结构

```
src/main/java/org/example/smartcustomer/
├── config/
│   └── AiConfig.java                 # AI配置
├── controller/
│   ├── ChatController.java           # 对话控制器（流式）
│   └── ConversationController.java   # 会话管理控制器
├── service/
│   ├── ChatService.java              # 对话服务（流式）
│   ├── IntentAnalyzer.java           # 意图识别服务
│   └── ConversationService.java      # 会话服务
├── dto/
│   ├── ChatRequest.java              # 对话请求DTO
│   ├── Intent.java                   # 意图DTO
│   └── CodeRepoInfo.java             # 代码仓库信息DTO
└── exception/
    └── AIModelException.java         # AI模型异常
```

---

## Task 1: 添加Spring AI Alibaba依赖

**Files:**
- Modify: `pom.xml`

- [ ] **Step 1: 添加依赖到pom.xml**

```xml
<!-- Spring AI Alibaba -->
<dependency>
    <groupId>com.alibaba.cloud.ai</groupId>
    <artifactId>spring-ai-alibaba-starter</artifactId>
    <version>0.8.1</version>
</dependency>

<!-- Spring WebFlux for SSE -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-webflux</artifactId>
</dependency>
```

- [ ] **Step 2: 解析依赖**

Run: `mvn dependency:resolve`
Expected: 成功解析

- [ ] **Step 3: 提交变更**

```bash
git add pom.xml
git commit -m "feat: add Spring AI Alibaba and WebFlux dependencies"
```

---

## Task 2: 创建AI配置

**Files:**
- Create: `src/main/java/org/example/smartcustomer/config/AiConfig.java`

- [ ] **Step 1: 创建AiConfig.java**

```java
package org.example.smartcustomer.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.ai.chat.client.ChatClient;

@Configuration
public class AiConfig {
    
    // Spring AI Alibaba会自动配置ChatModel
    // 这里只需配置ChatClient
    
    @Bean
    public ChatClient chatClient(org.springframework.ai.chat.model.ChatModel chatModel) {
        return ChatClient.builder(chatModel).build();
    }
}
```

- [ ] **Step 2: 更新application.yml添加AI配置**

```yaml
spring:
  ai:
    alibaba:
      dashscope:
        api-key: ${DASHSCOPE_API_KEY}
        model: qwen-plus
        stream: true
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/config/AiConfig.java src/main/resources/application.yml
git commit -m "feat: add AI configuration"
```

---

## Task 3: 创建意图相关DTO

**Files:**
- Create: `src/main/java/org/example/smartcustomer/dto/Intent.java`
- Create: `src/main/java/org/example/smartcustomer/dto/CodeRepoInfo.java`
- Create: `src/main/java/org/example/smartcustomer/dto/ChatRequest.java`

- [ ] **Step 1: 创建Intent.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Intent {
    
    private boolean hasJiraId;
    private String jiraId;
    
    private boolean hasCodeRepo;
    private CodeRepoInfo codeRepo;
    
    private boolean needCodeAnalysis;
    private String className;
    private String methodName;
    
    private List<String> keywords;
    private String problemType;
    
    private String originalMessage;
}
```

- [ ] **Step 2: 创建CodeRepoInfo.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CodeRepoInfo {
    
    private String baseUrl;
    private String projectKey;
    private String repoSlug;
}
```

- [ ] **Step 3: 创建ChatRequest.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;

@Data
public class ChatRequest {
    
    private String conversationId;
    private String message;
    private String userId;
}
```

- [ ] **Step 4: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/dto/
git commit -m "feat: add Intent and ChatRequest DTOs"
```

---

## Task 4: 创建意图识别服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/IntentAnalyzer.java`

- [ ] **Step 1: 创建IntentAnalyzer.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.Intent;
import org.example.smartcustomer.dto.CodeRepoInfo;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class IntentAnalyzer {
    
    // Jira单号正则: 如 PROJ-123, ATS-456
    private static final Pattern JIRA_PATTERN = Pattern.compile("([A-Z]+-\\d+)");
    
    // Bitbucket仓库地址正则
    private static final Pattern BITBUCKET_PATTERN = Pattern.compile(
        "https?://([^/]+)/projects/([^/]+)/repos/([^/]+)"
    );
    
    // 类名.方法名 正则: 如 UserService.checkUser()
    private static final Pattern METHOD_PATTERN = Pattern.compile(
        "([A-Za-z][A-Za-z0-9]*)\\.([A-Za-z][A-Za-z0-9]*)\\(\\)"
    );
    
    // 问题关键字列表
    private static final List<String> PROBLEM_KEYWORDS = List.of(
        "数据库", "服务", "API", "接口", "超时", "报错", "异常", 
        "重启", "配置", "日志", "连接", "性能", "内存", "CPU",
        "线程", "死锁", "慢查询", "缓存", "网络"
    );
    
    public Intent analyze(String userMessage) {
        Intent intent = new Intent();
        intent.setOriginalMessage(userMessage);
        intent.setKeywords(new ArrayList<>());
        
        // 1. 识别Jira单号
        Matcher jiraMatcher = JIRA_PATTERN.matcher(userMessage);
        if (jiraMatcher.find()) {
            intent.setHasJiraId(true);
            intent.setJiraId(jiraMatcher.group(1));
        }
        
        // 2. 识别Bitbucket仓库地址
        Matcher bitbucketMatcher = BITBUCKET_PATTERN.matcher(userMessage);
        if (bitbucketMatcher.find()) {
            intent.setHasCodeRepo(true);
            intent.setCodeRepo(new CodeRepoInfo(
                bitbucketMatcher.group(1),  // baseUrl
                bitbucketMatcher.group(2),  // projectKey
                bitbucketMatcher.group(3)   // repoSlug
            ));
        }
        
        // 3. 识别代码相关（类名.方法名）
        Matcher methodMatcher = METHOD_PATTERN.matcher(userMessage);
        if (methodMatcher.find()) {
            intent.setNeedCodeAnalysis(true);
            intent.setClassName(methodMatcher.group(1));
            intent.setMethodName(methodMatcher.group(2));
        }
        
        // 4. 提取关键字
        for (String keyword : PROBLEM_KEYWORDS) {
            if (userMessage.contains(keyword)) {
                intent.getKeywords().add(keyword);
            }
        }
        
        // 5. 判断问题类型（基于关键字）
        if (!intent.getKeywords().isEmpty()) {
            intent.setProblemType(determineProblemType(intent.getKeywords()));
        }
        
        return intent;
    }
    
    private String determineProblemType(List<String> keywords) {
        if (keywords.contains("数据库") || keywords.contains("连接") || keywords.contains("慢查询")) {
            return "数据库问题";
        }
        if (keywords.contains("服务") || keywords.contains("重启") || keywords.contains("线程")) {
            return "服务问题";
        }
        if (keywords.contains("API") || keywords.contains("接口") || keywords.contains("超时")) {
            return "API问题";
        }
        if (keywords.contains("配置") || keywords.contains("缓存")) {
            return "配置问题";
        }
        if (keywords.contains("网络") || keywords.contains("性能")) {
            return "性能问题";
        }
        return "其他问题";
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/IntentAnalyzer.java
git commit -m "feat: add IntentAnalyzer service"
```

---

## Task 5: 创建会话服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/ConversationService.java`

- [ ] **Step 1: 创建ConversationService.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.entity.Conversation;
import org.example.smartcustomer.entity.Message;
import org.example.smartcustomer.repository.ConversationRepository;
import org.example.smartcustomer.repository.MessageRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class ConversationService {
    
    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    
    public ConversationService(ConversationRepository conversationRepository, 
                               MessageRepository messageRepository) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }
    
    public Conversation createConversation(String userId) {
        Conversation conversation = new Conversation();
        conversation.setId(UUID.randomUUID().toString());
        conversation.setUserId(userId);
        conversation.setStatus(Conversation.ConversationStatus.ACTIVE);
        
        return conversationRepository.save(conversation);
    }
    
    public Conversation getOrCreateConversation(String conversationId, String userId) {
        if (conversationId != null && !conversationId.isEmpty()) {
            return conversationRepository.findById(conversationId)
                    .orElse(createConversation(userId));
        }
        return createConversation(userId);
    }
    
    public Conversation getConversation(String conversationId) {
        return conversationRepository.findById(conversationId)
                .orElseThrow(() -> new RuntimeException("会话不存在"));
    }
    
    public List<Conversation> getUserConversations(String userId) {
        return conversationRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }
    
    public void linkJiraToConversation(String conversationId, String jiraId) {
        Conversation conversation = getConversation(conversationId);
        conversation.setJiraId(jiraId);
        conversationRepository.save(conversation);
    }
    
    public Message saveMessage(String conversationId, Message.MessageRole role, String content) {
        Message message = new Message();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setMessageType(Message.MessageType.TEXT);
        
        return messageRepository.save(message);
    }
    
    public Message saveMessageWithType(String conversationId, Message.MessageRole role, 
                                        String content, Message.MessageType type, String metadata) {
        Message message = new Message();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setMessageType(type);
        message.setMetadata(metadata);
        
        return messageRepository.save(message);
    }
    
    public List<Message> getConversationMessages(String conversationId) {
        return messageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/ConversationService.java
git commit -m "feat: add ConversationService"
```

---

## Task 6: 创建对话服务（流式）

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/ChatService.java`

- [ ] **Step 1: 创建ChatService.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.ChatRequest;
import org.example.smartcustomer.dto.Intent;
import org.example.smartcustomer.entity.Conversation;
import org.example.smartcustomer.entity.Message;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Service
public class ChatService {
    
    private final ChatClient chatClient;
    private final IntentAnalyzer intentAnalyzer;
    private final ConversationService conversationService;
    
    public ChatService(ChatClient chatClient, IntentAnalyzer intentAnalyzer,
                       ConversationService conversationService) {
        this.chatClient = chatClient;
        this.intentAnalyzer = intentAnalyzer;
        this.conversationService = conversationService;
    }
    
    public Flux<String> chatStream(ChatRequest request) {
        // 1. 获取或创建会话
        Conversation conversation = conversationService.getOrCreateConversation(
            request.getConversationId(), request.getUserId());
        
        // 2. 保存用户消息
        conversationService.saveMessage(conversation.getId(), Message.MessageRole.USER, request.getMessage());
        
        // 3. 意图识别
        Intent intent = intentAnalyzer.analyze(request.getMessage());
        
        // 4. 保存意图识别结果（作为metadata）
        conversationService.saveMessageWithType(
            conversation.getId(),
            Message.MessageRole.SYSTEM,
            "意图识别完成",
            Message.MessageType.INTENT,
            intentToJson(intent)
        );
        
        // 5. 根据意图生成回复
        String systemPrompt = buildSystemPrompt(intent);
        String userPrompt = buildUserPrompt(intent);
        
        // 6. 流式调用大模型
        Flux<String> responseFlux = chatClient.prompt()
            .system(systemPrompt)
            .user(userPrompt)
            .stream()
            .content()
            .map(chunk -> formatSseMessage("text", chunk));
        
        // 7. 添加完成标记
        responseFlux = responseFlux.concatWith(
            Flux.just(formatSseMessage("done", "{\"conversationId\":\"" + conversation.getId() + "\"}"))
        );
        
        return responseFlux;
    }
    
    private String buildSystemPrompt(Intent intent) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("你是一个技术支持助手，帮助用户分析和解决技术问题。\n\n");
        
        if (intent.isHasJiraId()) {
            prompt.append("用户提供了Jira单号: ").append(intent.getJiraId()).append("\n");
            prompt.append("请帮助分析Jira单中的问题并提供解决方案。\n");
        }
        
        if (intent.isHasCodeRepo()) {
            prompt.append("用户提供了代码仓库地址。\n");
            prompt.append("仓库: ").append(intent.getCodeRepo().getProjectKey())
                  .append("/").append(intent.getCodeRepo().getRepoSlug()).append("\n");
        }
        
        if (!intent.getKeywords().isEmpty()) {
            prompt.append("检测到关键字: ").append(intent.getKeywords()).append("\n");
            prompt.append("问题类型: ").append(intent.getProblemType()).append("\n");
        }
        
        prompt.append("\n请根据用户描述，分析问题并提供帮助。\n");
        
        return prompt.toString();
    }
    
    private String buildUserPrompt(Intent intent) {
        return intent.getOriginalMessage();
    }
    
    private String formatSseMessage(String type, String content) {
        return "data: " + content.replace("\n", "\\n") + "\n\n";
    }
    
    private String intentToJson(Intent intent) {
        return String.format("{\"hasJiraId\":%b,\"jiraId\":\"%s\",\"hasCodeRepo\":%b,\"keywords\":%s}",
            intent.isHasJiraId(),
            intent.getJiraId() != null ? intent.getJiraId() : "",
            intent.isHasCodeRepo(),
            intent.getKeywords() != null ? intent.getKeywords().toString() : "[]"
        );
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/ChatService.java
git commit -m "feat: add ChatService with streaming support"
```

---

## Task 7: 创建对话控制器

**Files:**
- Create: `src/main/java/org/example/smartcustomer/controller/ChatController.java`

- [ ] **Step 1: 创建ChatController.java**

```java
package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.ChatRequest;
import org.example.smartcustomer.security.JwtUtils;
import org.example.smartcustomer.service.ChatService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    
    private final ChatService chatService;
    private final JwtUtils jwtUtils;
    
    public ChatController(ChatService chatService, JwtUtils jwtUtils) {
        this.chatService = chatService;
        this.jwtUtils = jwtUtils;
    }
    
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> chatStream(
            @RequestBody ChatRequest request,
            @RequestHeader("Authorization") String authHeader) {
        
        // 从Token中提取用户ID
        String token = authHeader.substring(7);
        String userId = jwtUtils.extractUserId(token);
        request.setUserId(userId);
        
        return chatService.chatStream(request);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/controller/ChatController.java
git commit -m "feat: add ChatController with SSE endpoint"
```

---

## Task 8: 创建会话管理控制器

**Files:**
- Create: `src/main/java/org/example/smartcustomer/controller/ConversationController.java`

- [ ] **Step 1: 创建ConversationController.java**

```java
package org.example.smartcustomer.controller;

import org.example.smartcustomer.entity.Conversation;
import org.example.smartcustomer.entity.Message;
import org.example.smartcustomer.security.JwtUtils;
import org.example.smartcustomer.service.ConversationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/conversation")
public class ConversationController {
    
    private final ConversationService conversationService;
    private final JwtUtils jwtUtils;
    
    public ConversationController(ConversationService conversationService, JwtUtils jwtUtils) {
        this.conversationService = conversationService;
        this.jwtUtils = jwtUtils;
    }
    
    @PostMapping("/create")
    public ResponseEntity<String> createConversation(@RequestHeader("Authorization") String authHeader) {
        String token = authHeader.substring(7);
        String userId = jwtUtils.extractUserId(token);
        
        Conversation conversation = conversationService.createConversation(userId);
        return ResponseEntity.ok(conversation.getId());
    }
    
    @GetMapping("/list")
    public ResponseEntity<List<Conversation>> getUserConversations(@RequestHeader("Authorization") String authHeader) {
        String token = authHeader.substring(7);
        String userId = jwtUtils.extractUserId(token);
        
        List<Conversation> conversations = conversationService.getUserConversations(userId);
        return ResponseEntity.ok(conversations);
    }
    
    @GetMapping("/{conversationId}/messages")
    public ResponseEntity<List<Message>> getConversationMessages(@PathVariable String conversationId) {
        List<Message> messages = conversationService.getConversationMessages(conversationId);
        return ResponseEntity.ok(messages);
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/controller/ConversationController.java
git commit -m "feat: add ConversationController"
```

---

## Task 9: 创建AI模型异常

**Files:**
- Create: `src/main/java/org/example/smartcustomer/exception/AIModelException.java`

- [ ] **Step 1: 创建AIModelException.java**

```java
package org.example.smartcustomer.exception;

public class AIModelException extends BusinessException {
    
    public AIModelException(String message) {
        super(message, "AI_001");
    }
    
    public AIModelException(String message, Throwable cause) {
        super(message + ": " + cause.getMessage(), "AI_001");
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/exception/AIModelException.java
git commit -m "feat: add AIModelException"
```

---

## Task 10: 创建意图识别测试

**Files:**
- Create: `src/test/java/org/example/smartcustomer/service/IntentAnalyzerTest.java`

- [ ] **Step 1: 创建IntentAnalyzerTest.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.Intent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IntentAnalyzerTest {
    
    private final IntentAnalyzer intentAnalyzer = new IntentAnalyzer();
    
    @Test
    void testAnalyze_WithJiraId() {
        String message = "PROJ-123单号，数据库报错了";
        
        Intent intent = intentAnalyzer.analyze(message);
        
        assertTrue(intent.isHasJiraId());
        assertEquals("PROJ-123", intent.getJiraId());
        assertTrue(intent.getKeywords().contains("数据库"));
    }
    
    @Test
    void testAnalyze_WithCodeRepo() {
        String message = "项目报错，代码地址 https://bbt2.tuniu.org/projects/ATS/repos/aft/browse";
        
        Intent intent = intentAnalyzer.analyze(message);
        
        assertTrue(intent.isHasCodeRepo());
        assertEquals("bbt2.tuniu.org", intent.getCodeRepo().getBaseUrl());
        assertEquals("ATS", intent.getCodeRepo().getProjectKey());
        assertEquals("aft", intent.getCodeRepo().getRepoSlug());
    }
    
    @Test
    void testAnalyze_WithMethod() {
        String message = "UserService.checkUser() 方法超时";
        
        Intent intent = intentAnalyzer.analyze(message);
        
        assertTrue(intent.isNeedCodeAnalysis());
        assertEquals("UserService", intent.getClassName());
        assertEquals("checkUser", intent.getMethodName());
    }
    
    @Test
    void testAnalyze_NoJiraId() {
        String message = "数据库连接超时怎么办";
        
        Intent intent = intentAnalyzer.analyze(message);
        
        assertFalse(intent.isHasJiraId());
        assertTrue(intent.getKeywords().contains("数据库"));
        assertTrue(intent.getKeywords().contains("超时"));
        assertEquals("数据库问题", intent.getProblemType());
    }
    
    @Test
    void testAnalyze_AllFeatures() {
        String message = "PROJ-456报错，代码地址 https://bbt2.tuniu.org/projects/SVC/repos/api/browse，OrderService.process() 超时";
        
        Intent intent = intentAnalyzer.analyze(message);
        
        assertTrue(intent.isHasJiraId());
        assertEquals("PROJ-456", intent.getJiraId());
        assertTrue(intent.isHasCodeRepo());
        assertTrue(intent.isNeedCodeAnalysis());
        assertEquals("OrderService", intent.getClassName());
        assertTrue(intent.getKeywords().contains("超时"));
    }
}
```

- [ ] **Step 2: 运行测试**

Run: `mvn test -Dtest=IntentAnalyzerTest`
Expected: Tests pass

- [ ] **Step 3: 提交变更**

```bash
git add src/test/java/org/example/smartcustomer/service/IntentAnalyzerTest.java
git commit -m "test: add IntentAnalyzer tests"
```

---

## Task 11: 验证对话模块

**Files:**
- None

- [ ] **Step 1: 编译项目**

Run: `mvn clean compile`
Expected: BUILD SUCCESS

- [ ] **Step 2: 运行所有测试**

Run: `mvn test`
Expected: All tests pass

- [ ] **Step 3: 最终提交**

```bash
git add .
git commit -m "feat: complete Phase 3 - chat and intent recognition module"
```

---

## 验收标准

1. 用户可创建会话（POST /api/conversation/create）
2. 用户可获取会话列表（GET /api/conversation/list）
3. 用户可进行流式对话（POST /api/chat/stream，SSE格式）
4. 意图识别正确提取Jira单号
5. 意图识别正确提取Bitbucket仓库地址
6. 意图识别正确提取代码类名和方法名
7. 意图识别正确提取问题关键字

---

## 下一阶段

完成本阶段后，进入 **Phase 4: Jira集成模块**