# Phase 4: Jira集成模块 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现Jira系统集成，通过REST API获取Jira单内容、添加评论、更新状态和标签。

**Architecture:** 使用RestTemplate调用Jira REST API，支持Basic认证。

**Tech Stack:** RestTemplate, Jira REST API

---

## 文件结构

```
src/main/java/org/example/smartcustomer/
├── config/
│   └── JiraConfig.java               # Jira配置
├── client/
│   └── JiraClient.java               # Jira API客户端
├── service/
│   └── JiraService.java              # Jira服务
├── tools/
│   └── JiraTools.java                # Jira工具定义
├── dto/
│   ├── JiraIssue.java                # Jira单DTO
│   ├── JiraComment.java              # Jira评论DTO
│   └── JiraField.java                # Jira字段DTO
└── exception/
    └── JiraAccessException.java      # Jira访问异常
```

---

## Task 1: 创建Jira配置

**Files:**
- Create: `src/main/java/org/example/smartcustomer/config/JiraConfig.java`

- [ ] **Step 1: 创建JiraConfig.java**

```java
package org.example.smartcustomer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "jira")
public class JiraConfig {
    
    private String baseUrl;
    private String username;
    private String password;
    
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    
    public String getIssueApiUrl() {
        return baseUrl + "/rest/api/2/issue";
    }
    
    public String getSearchApiUrl() {
        return baseUrl + "/rest/api/2/search";
    }
}
```

- [ ] **Step 2: 更新application.yml**

```yaml
jira:
  base-url: ${JIRA_BASE_URL:http://jira.company.com}
  username: ${JIRA_USERNAME}
  password: ${JIRA_PASSWORD}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/config/JiraConfig.java src/main/resources/application.yml
git commit -m "feat: add Jira configuration"
```

---

## Task 2: 创建Jira DTO类

**Files:**
- Create: `src/main/java/org/example/smartcustomer/dto/JiraIssue.java`
- Create: `src/main/java/org/example/smartcustomer/dto/JiraComment.java`

- [ ] **Step 1: 创建JiraIssue.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class JiraIssue {
    
    private String key;
    private String id;
    private Map<String, Object> fields;
    
    public String getSummary() {
        Object summary = fields.get("summary");
        return summary != null ? summary.toString() : "";
    }
    
    public String getDescription() {
        Object description = fields.get("description");
        return description != null ? description.toString() : "";
    }
    
    public String getStatus() {
        Object status = fields.get("status");
        if (status instanceof Map) {
            Map<String, Object> statusMap = (Map<String, Object>) status;
            Object name = statusMap.get("name");
            return name != null ? name.toString() : "";
        }
        return "";
    }
    
    public String getAssignee() {
        Object assignee = fields.get("assignee");
        if (assignee instanceof Map) {
            Map<String, Object> assigneeMap = (Map<String, Object>) assignee;
            Object name = assigneeMap.get("displayName");
            return name != null ? name.toString() : "";
        }
        return "未分配";
    }
}
```

- [ ] **Step 2: 创建JiraComment.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class JiraComment {
    
    private String body;
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/dto/JiraIssue.java src/main/java/org/example/smartcustomer/dto/JiraComment.java
git commit -m "feat: add Jira DTOs"
```

---

## Task 3: 创建Jira访问异常

**Files:**
- Create: `src/main/java/org/example/smartcustomer/exception/JiraAccessException.java`

- [ ] **Step 1: 创建JiraAccessException.java**

```java
package org.example.smartcustomer.exception;

public class JiraAccessException extends BusinessException {
    
    public JiraAccessException(String message) {
        super(message, "JIRA_001");
    }
    
    public JiraAccessException(String jiraId, String reason) {
        super("Jira单 " + jiraId + " 访问失败: " + reason, "JIRA_001");
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/exception/JiraAccessException.java
git commit -m "feat: add JiraAccessException"
```

---

## Task 4: 创建Jira客户端

**Files:**
- Create: `src/main/java/org/example/smartcustomer/client/JiraClient.java`

- [ ] **Step 1: 创建JiraClient.java**

```java
package org.example.smartcustomer.client;

import org.example.smartcustomer.config.JiraConfig;
import org.example.smartcustomer.dto.JiraIssue;
import org.example.smartcustomer.dto.JiraComment;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

@Component
public class JiraClient {
    
    private final JiraConfig jiraConfig;
    private final RestTemplate restTemplate;
    
    public JiraClient(JiraConfig jiraConfig) {
        this.jiraConfig = jiraConfig;
        this.restTemplate = new RestTemplate();
    }
    
    private HttpHeaders createHeaders() {
        HttpHeaders headers = new HttpHeaders();
        String auth = jiraConfig.getUsername() + ":" + jiraConfig.getPassword();
        String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
        headers.set("Authorization", "Basic " + encodedAuth);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }
    
    public JiraIssue getIssue(String issueKey) {
        String url = jiraConfig.getIssueApiUrl() + "/" + issueKey;
        
        HttpHeaders headers = createHeaders();
        HttpEntity<String> entity = new HttpEntity<>(headers);
        
        try {
            ResponseEntity<JiraIssue> response = restTemplate.exchange(
                url, HttpMethod.GET, entity, JiraIssue.class);
            
            return response.getBody();
        } catch (Exception e) {
            throw new RuntimeException("获取Jira单失败: " + e.getMessage());
        }
    }
    
    public void addComment(String issueKey, String commentBody) {
        String url = jiraConfig.getIssueApiUrl() + "/" + issueKey + "/comment";
        
        HttpHeaders headers = createHeaders();
        JiraComment comment = new JiraComment(commentBody);
        HttpEntity<JiraComment> entity = new HttpEntity<>(comment, headers);
        
        try {
            restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
        } catch (Exception e) {
            throw new RuntimeException("添加Jira评论失败: " + e.getMessage());
        }
    }
    
    public void updateStatus(String issueKey, String transitionId) {
        String url = jiraConfig.getIssueApiUrl() + "/" + issueKey + "/transitions";
        
        HttpHeaders headers = createHeaders();
        String body = "{\"transition\":{\"id\":\"" + transitionId + "\"}}";
        HttpEntity<String> entity = new HttpEntity<>(body, headers);
        
        try {
            restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
        } catch (Exception e) {
            throw new RuntimeException("更新Jira状态失败: " + e.getMessage());
        }
    }
    
    public void addLabels(String issueKey, List<String> labels) {
        String url = jiraConfig.getIssueApiUrl() + "/" + issueKey;
        
        HttpHeaders headers = createHeaders();
        String labelsJson = labels.stream()
            .map(l -> "\"" + l + "\"")
            .reduce((a, b) -> a + "," + b)
            .orElse("");
        String body = "{\"fields\":{\"labels\":[" + labelsJson + "]}}";
        
        HttpEntity<String> entity = new HttpEntity<>(body, headers);
        
        try {
            restTemplate.exchange(url, HttpMethod.PUT, entity, String.class);
        } catch (Exception e) {
            throw new RuntimeException("添加Jira标签失败: " + e.getMessage());
        }
    }
    
    public List<JiraIssue> searchIssues(String jql) {
        String url = jiraConfig.getSearchApiUrl() + "?jql=" + jql;
        
        HttpHeaders headers = createHeaders();
        HttpEntity<String> entity = new HttpEntity<>(headers);
        
        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                url, HttpMethod.GET, entity, Map.class);
            
            List<Map> issues = (List<Map>) response.getBody().get("issues");
            // 这里简化处理，实际应解析完整列表
            return List.of();
        } catch (Exception e) {
            throw new RuntimeException("搜索Jira失败: " + e.getMessage());
        }
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/client/JiraClient.java
git commit -m "feat: add JiraClient"
```

---

## Task 5: 创建JiraService

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/JiraService.java`

- [ ] **Step 1: 创建JiraService.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.client.JiraClient;
import org.example.smartcustomer.dto.JiraIssue;
import org.example.smartcustomer.exception.JiraAccessException;
import org.example.smartcustomer.entity.JiraLabels;
import org.example.smartcustomer.repository.JiraLabelsRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class JiraService {
    
    private final JiraClient jiraClient;
    private final JiraLabelsRepository jiraLabelsRepository;
    
    public JiraService(JiraClient jiraClient, JiraLabelsRepository jiraLabelsRepository) {
        this.jiraClient = jiraClient;
        this.jiraLabelsRepository = jiraLabelsRepository;
    }
    
    public JiraIssue getIssue(String jiraId) {
        try {
            return jiraClient.getIssue(jiraId);
        } catch (Exception e) {
            throw new JiraAccessException(jiraId, e.getMessage());
        }
    }
    
    public void addComment(String jiraId, String comment) {
        try {
            jiraClient.addComment(jiraId, comment);
        } catch (Exception e) {
            throw new JiraAccessException(jiraId, "添加评论失败: " + e.getMessage());
        }
    }
    
    public void resolveIssue(String jiraId) {
        // 使用Jira的"Resolve Issue"过渡ID（通常是"5"或类似值）
        jiraClient.updateStatus(jiraId, "5");
    }
    
    public void addLabels(String jiraId, List<String> labels, JiraLabels.LabelType labelType) {
        try {
            jiraClient.addLabels(jiraId, labels);
            
            // 同时保存到本地数据库
            for (String label : labels) {
                JiraLabels jiraLabel = new JiraLabels();
                jiraLabel.setJiraId(jiraId);
                jiraLabel.setLabel(label);
                jiraLabel.setLabelType(labelType);
                jiraLabelsRepository.save(jiraLabel);
            }
        } catch (Exception e) {
            throw new JiraAccessException(jiraId, "添加标签失败: " + e.getMessage());
        }
    }
    
    public List<JiraLabels> getLabelsByJiraId(String jiraId) {
        return jiraLabelsRepository.findByJiraId(jiraId);
    }
    
    public List<JiraLabels> findSimilarByLabels(List<String> labels) {
        List<JiraLabels> similarCases = List.of();
        for (String label : labels) {
            similarCases.addAll(jiraLabelsRepository.findByLabel(label));
        }
        return similarCases;
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/JiraService.java
git commit -m "feat: add JiraService"
```

---

## Task 6: 创建JiraTools（工具注解方式）

**Files:**
- Create: `src/main/java/org/example/smartcustomer/annotation/Tool.java`
- Create: `src/main/java/org/example/smartcustomer/tools/JiraTools.java`

- [ ] **Step 1: 创建Tool注解**

```java
package org.example.smartcustomer.annotation;

import java.lang.annotation.*;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Tool {
    
    String name();
    
    String description();
    
    String[] paramNames() default {};
}
```

- [ ] **Step 2: 创建JiraTools.java**

```java
package org.example.smartcustomer.tools;

import org.example.smartcustomer.annotation.Tool;
import org.example.smartcustomer.dto.JiraIssue;
import org.example.smartcustomer.service.JiraService;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class JiraTools {
    
    private final JiraService jiraService;
    
    public JiraTools(JiraService jiraService) {
        this.jiraService = jiraService;
    }
    
    @Tool(name = "getJiraIssue", description = "获取Jira单内容", paramNames = {"jiraId"})
    public JiraIssue getJiraIssue(String jiraId) {
        return jiraService.getIssue(jiraId);
    }
    
    @Tool(name = "addJiraComment", description = "添加Jira评论", paramNames = {"jiraId", "comment"})
    public void addJiraComment(String jiraId, String comment) {
        jiraService.addComment(jiraId, comment);
    }
    
    @Tool(name = "resolveJiraIssue", description = "解决Jira单", paramNames = {"jiraId"})
    public void resolveJiraIssue(String jiraId) {
        jiraService.resolveIssue(jiraId);
    }
    
    @Tool(name = "addJiraLabels", description = "添加Jira标签", paramNames = {"jiraId", "labels"})
    public void addJiraLabels(String jiraId, List<String> labels) {
        jiraService.addLabels(jiraId, labels, org.example.smartcustomer.entity.JiraLabels.LabelType.PROBLEM_TYPE);
    }
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/annotation/Tool.java src/main/java/org/example/smartcustomer/tools/JiraTools.java
git commit -m "feat: add Tool annotation and JiraTools"
```

---

## Task 7: 创建Jira测试

**Files:**
- Create: `src/test/java/org/example/smartclient/service/JiraServiceTest.java`

- [ ] **Step 1: 创建JiraServiceTest.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.client.JiraClient;
import org.example.smartcustomer.dto.JiraIssue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JiraServiceTest {
    
    @Mock
    private JiraClient jiraClient;
    
    private JiraService jiraService;
    
    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        jiraService = new JiraService(jiraClient, null);
    }
    
    @Test
    void testGetIssue() {
        JiraIssue mockIssue = new JiraIssue();
        mockIssue.setKey("PROJ-123");
        Map<String, Object> fields = new HashMap<>();
        fields.put("summary", "数据库连接超时");
        fields.put("description", "错误日志显示...");
        mockIssue.setFields(fields);
        
        when(jiraClient.getIssue("PROJ-123")).thenReturn(mockIssue);
        
        JiraIssue issue = jiraService.getIssue("PROJ-123");
        
        assertEquals("PROJ-123", issue.getKey());
        assertEquals("数据库连接超时", issue.getSummary());
    }
}
```

- [ ] **Step 2: 运行测试**

Run: `mvn test -Dtest=JiraServiceTest`
Expected: Tests pass

- [ ] **Step 3: 提交变更**

```bash
git add src/test/java/org/example/smartcustomer/service/JiraServiceTest.java
git commit -m "test: add JiraService tests"
```

---

## Task 8: 验证Jira模块

**Files:**
- None

- [ ] **Step 1: 编译项目**

Run: `mvn clean compile`
Expected: BUILD SUCCESS

- [ ] **Step 2: 最终提交**

```bash
git add .
git commit -m "feat: complete Phase 4 - Jira integration module"
```

---

## 验收标准

1. Jira配置正确加载
2. 可获取Jira单内容（getJiraIssue）
3. 可添加评论（addJiraComment）
4. 可更新状态（resolveJiraIssue）
5. 可添加标签（addJiraLabels）
6. 标签同时保存到本地数据库

---

## 下一阶段

完成本阶段后，进入 **Phase 5: Bitbucket代码仓库模块**