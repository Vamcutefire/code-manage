# Phase 1: 基础框架搭建 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 搭建可启动的Spring Boot基础框架，包含Maven配置、实体类、Repository、配置文件和数据库初始化。

**Architecture:** 采用Spring Boot 3.2.x + Spring Data JPA架构，实体类与数据库表映射，使用Hibernate自动创建表结构。

**Tech Stack:** Spring Boot 3.2.x, Spring Data JPA, MySQL 8.0, Lombok

---

## 文件结构

```
code-graph/
├── pom.xml                              # Maven依赖配置
├── src/main/java/org/example/
│   ├── Application.java                 # 启动类
│   └── smartcustomer/
│       ├── entity/                      # 实体类（11个）
│       │   ├── User.java
│       │   ├── Conversation.java
│       │   ├── Message.java
│       │   ├── KnowledgeDocument.java
│       │   ├── ExecutionStep.java
│       │   ├── ToolRegistry.java
│       │   ├── ExecutionHistory.java
│       │   ├── JiraLabels.java
│       │   ├── SimilarCase.java
│       │   ├── OperationFlow.java       # 流程定义实体
│       │   └── CodeFileIndex.java       # 代码文件索引实体
│       └── repository/                  # Repository接口（11个）
│           ├── UserRepository.java
│           ├── ConversationRepository.java
│           ├── MessageRepository.java
│           ├── KnowledgeDocumentRepository.java
│           ├── ExecutionStepRepository.java
│           ├── ToolRegistryRepository.java
│           ├── ExecutionHistoryRepository.java
│           ├── JiraLabelsRepository.java
│           ├── SimilarCaseRepository.java
│           ├── OperationFlowRepository.java  # 流程定义Repository
│           └── CodeFileIndexRepository.java  # 代码文件索引Repository
├── src/main/resources/
│   ├── application.yml                  # 主配置
│   ├── application-dev.yml              # 开发配置
│   └── application-prod.yml             # 生产配置
└── src/test/java/org/example/smartcustomer/
    └── entity/                          # 实体测试
        └── UserTest.java
```

---

## Task 1: 更新Maven配置

**Files:**
- Modify: `pom.xml`

- [ ] **Step 1: 更新pom.xml为Spring Boot项目**

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0" 
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 
         http://maven.apache.org/maven-v4_0_0.xsd">
    <modelVersion>4.0.0</modelVersion>
    
    <groupId>org.example</groupId>
    <artifactId>code-graph</artifactId>
    <version>1.0-SNAPSHOT</version>
    <packaging>jar</packaging>
    <name>Jira Tech Support System</name>
    
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.2.0</version>
        <relativePath/>
    </parent>
    
    <properties>
        <java.version>17</java.version>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    </properties>
    
    <dependencies>
        <!-- Spring Boot Web -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        
        <!-- Spring Data JPA -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-jpa</artifactId>
        </dependency>
        
        <!-- MySQL Driver -->
        <dependency>
            <groupId>com.mysql</groupId>
            <artifactId>mysql-connector-j</artifactId>
            <version>8.0.33</version>
        </dependency>
        
        <!-- Lombok -->
        <dependency>
            <groupId>org.projectlombok</groupId>
            <artifactId>lombok</artifactId>
            <optional>true</optional>
        </dependency>
        
        <!-- Spring Boot Test -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
        
        <!-- H2 Database for Testing -->
        <dependency>
            <groupId>com.h2database</groupId>
            <artifactId>h2</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>
    
    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
                <configuration>
                    <excludes>
                        <exclude>
                            <groupId>org.projectlombok</groupId>
                            <artifactId>lombok</artifactId>
                        </exclude>
                    </excludes>
                </configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 2: 验证Maven配置**

Run: `mvn dependency:resolve`
Expected: 成功解析所有依赖

- [ ] **Step 3: 提交变更**

```bash
git add pom.xml
git commit -m "feat: update pom.xml for Spring Boot 3.2.0 project"
```

---

## Task 2: 创建启动类

**Files:**
- Create: `src/main/java/org/example/Application.java`

- [ ] **Step 1: 创建Application.java**

```java
package org.example;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
```

- [ ] **Step 2: 验证启动类编译**

Run: `mvn compile`
Expected: BUILD SUCCESS

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/Application.java
git commit -m "feat: add Spring Boot Application class"
```

---

## Task 3: 创建配置文件

**Files:**
- Create: `src/main/resources/application.yml`
- Create: `src/main/resources/application-dev.yml`
- Create: `src/main/resources/application-prod.yml`

- [ ] **Step 1: 创建application.yml**

```yaml
server:
  port: 8080

spring:
  application:
    name: jira-tech-support
  
  datasource:
    url: jdbc:mysql://localhost:3306/jira_tech_support?useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true
    username: root
    password: ${DB_PASSWORD:root}
    driver-class-name: com.mysql.cj.jdbc.Driver
    
  jpa:
    hibernate:
      ddl-auto: update
    show-sql: true
    properties:
      hibernate:
        format_sql: true
        dialect: org.hibernate.dialect.MySQLDialect

logging:
  level:
    root: INFO
    org.example: DEBUG
```

- [ ] **Step 2: 创建application-dev.yml**

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/jira_tech_support_dev?useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true
    username: root
    password: root
    
  jpa:
    show-sql: true
    hibernate:
      ddl-auto: create-drop

logging:
  level:
    root: DEBUG
    org.example: DEBUG
```

- [ ] **Step 3: 创建application-prod.yml**

```yaml
spring:
  datasource:
    url: jdbc:mysql://prod-db:3306/jira_tech_support?useSSL=true&serverTimezone=Asia/Shanghai
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
    
  jpa:
    show-sql: false
    hibernate:
      ddl-auto: validate

logging:
  level:
    root: INFO
    org.example: INFO
```

- [ ] **Step 4: 提交变更**

```bash
git add src/main/resources/application.yml src/main/resources/application-dev.yml src/main/resources/application-prod.yml
git commit -m "feat: add application configuration files"
```

---

## Task 4: 创建User实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/User.java`
- Create: `src/main/java/org/example/smartcustomer/repository/UserRepository.java`

- [ ] **Step 1: 创建User.java**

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
@Table(name = "user")
public class User {
    
    @Id
    @Column(length = 64)
    private String id;
    
    @Column(length = 100, nullable = false, unique = true)
    private String username;
    
    @Column(name = "password_hash", length = 255, nullable = false)
    private String passwordHash;
    
    @Column(length = 200)
    private String email;
    
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private UserRole role = UserRole.USER;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    
    public enum UserRole {
        USER, OPERATOR, ADMIN
    }
}
```

- [ ] **Step 2: 创建UserRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, String> {
    
    Optional<User> findByUsername(String username);
    
    boolean existsByUsername(String username);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/User.java src/main/java/org/example/smartcustomer/repository/UserRepository.java
git commit -m "feat: add User entity and repository"
```

---

## Task 5: 创建Conversation实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/Conversation.java`
- Create: `src/main/java/org/example/smartcustomer/repository/ConversationRepository.java`

- [ ] **Step 1: 创建Conversation.java**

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
@Table(name = "conversation", indexes = {
    @Index(name = "idx_user", columnList = "user_id"),
    @Index(name = "idx_jira", columnList = "jira_id")
})
public class Conversation {
    
    @Id
    @Column(length = 64)
    private String id;
    
    @Column(name = "user_id", length = 64, nullable = false)
    private String userId;
    
    @Column(name = "jira_id", length = 50)
    private String jiraId;
    
    @Column(length = 200)
    private String title;
    
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private ConversationStatus status = ConversationStatus.ACTIVE;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    
    public enum ConversationStatus {
        ACTIVE, COMPLETED, PENDING
    }
}
```

- [ ] **Step 2: 创建ConversationRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ConversationRepository extends JpaRepository<Conversation, String> {
    
    List<Conversation> findByUserId(String userId);
    
    List<Conversation> findByUserIdOrderByCreatedAtDesc(String userId);
    
    Optional<Conversation> findByJiraId(String jiraId);
    
    List<Conversation> findByStatus(Conversation.ConversationStatus status);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/Conversation.java src/main/java/org/example/smartcustomer/repository/ConversationRepository.java
git commit -m "feat: add Conversation entity and repository"
```

---

## Task 6: 创建Message实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/Message.java`
- Create: `src/main/java/org/example/smartcustomer/repository/MessageRepository.java`

- [ ] **Step 1: 创建Message.java**

```java
package org.example.smartcustomer.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "message", indexes = {
    @Index(name = "idx_conversation", columnList = "conversation_id, created_at")
})
public class Message {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "conversation_id", length = 64, nullable = false)
    private String conversationId;
    
    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private MessageRole role;
    
    @Column(columnDefinition = "TEXT", nullable = false)
    private String content;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "message_type", length = 30)
    private MessageType messageType = MessageType.TEXT;
    
    @Column(columnDefinition = "JSON")
    private String metadata;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    
    public enum MessageRole {
        USER, ASSISTANT, SYSTEM
    }
    
    public enum MessageType {
        TEXT, SOLUTION, EXECUTION_RESULT, INTENT
    }
}
```

- [ ] **Step 2: 创建MessageRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MessageRepository extends JpaRepository<Message, Long> {
    
    List<Message> findByConversationIdOrderByCreatedAtAsc(String conversationId);
    
    List<Message> findByConversationId(String conversationId);
    
    List<Message> findByConversationIdAndRole(String conversationId, Message.MessageRole role);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/Message.java src/main/java/org/example/smartcustomer/repository/MessageRepository.java
git commit -m "feat: add Message entity and repository"
```

---

## Task 7: 创建KnowledgeDocument实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/KnowledgeDocument.java`
- Create: `src/main/java/org/example/smartcustomer/repository/KnowledgeDocumentRepository.java`

- [ ] **Step 1: 创建KnowledgeDocument.java**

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
@Table(name = "knowledge_document")
public class KnowledgeDocument {
    
    @Id
    @Column(length = 64)
    private String id;
    
    @Column(length = 200, nullable = false)
    private String title;
    
    @Column(columnDefinition = "TEXT")
    private String content;
    
    @Column(columnDefinition = "JSON")
    private String keywords;
    
    @Column(columnDefinition = "JSON")
    private String tags;
    
    @Column(name = "problem_type", length = 100)
    private String problemType;
    
    @Column(name = "file_path", length = 500)
    private String filePath;
    
    @Column(name = "file_type", length = 50)
    private String fileType;
    
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private DocumentStatus status = DocumentStatus.PENDING;
    
    @Column(length = 100)
    private String author;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    
    public enum DocumentStatus {
        PENDING, PARSED, VECTORIZED, ACTIVE
    }
}
```

- [ ] **Step 2: 创建KnowledgeDocumentRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.KnowledgeDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, String> {
    
    List<KnowledgeDocument> findByStatus(KnowledgeDocument.DocumentStatus status);
    
    List<KnowledgeDocument> findByProblemType(String problemType);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/KnowledgeDocument.java src/main/java/org/example/smartcustomer/repository/KnowledgeDocumentRepository.java
git commit -m "feat: add KnowledgeDocument entity and repository"
```

---

## Task 8: 创建ExecutionStep实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/ExecutionStep.java`
- Create: `src/main/java/org/example/smartcustomer/repository/ExecutionStepRepository.java`

- [ ] **Step 1: 创建ExecutionStep.java**

```java
package org.example.smartcustomer.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "execution_step")
public class ExecutionStep {
    
    @Id
    @Column(length = 64)
    private String id;
    
    @Column(name = "document_id", length = 64, nullable = false)
    private String documentId;
    
    @Column(name = "step_id", length = 20)
    private String stepId;
    
    @Column(name = "section_title", length = 200)
    private String sectionTitle;
    
    @Column(length = 500)
    private String action;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "operation_type", length = 30, nullable = false)
    private OperationType operationType;
    
    @Column(name = "tool_name", length = 100)
    private String toolName;
    
    @Column(columnDefinition = "JSON")
    private String params;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", length = 10)
    private RiskLevel riskLevel = RiskLevel.LOW;
    
    @Column(name = "need_confirm")
    private Boolean needConfirm = false;
    
    @Column(name = "auto_execute")
    private Boolean autoExecute = false;
    
    @Column(columnDefinition = "TEXT")
    private String notes;
    
    @Column(name = "original_text", columnDefinition = "TEXT")
    private String originalText;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    
    public enum OperationType {
        MANUAL_PAGE, API_CALL, COMMAND_EXEC, MANUAL_DECISION
    }
    
    public enum RiskLevel {
        LOW, MEDIUM, HIGH
    }
}
```

- [ ] **Step 2: 创建ExecutionStepRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.ExecutionStep;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ExecutionStepRepository extends JpaRepository<ExecutionStep, String> {
    
    List<ExecutionStep> findByDocumentId(String documentId);
    
    List<ExecutionStep> findByToolName(String toolName);
    
    List<ExecutionStep> findByOperationType(ExecutionStep.OperationType operationType);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/ExecutionStep.java src/main/java/org/example/smartcustomer/repository/ExecutionStepRepository.java
git commit -m "feat: add ExecutionStep entity and repository"
```

---

## Task 9: 创建ToolRegistry实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/ToolRegistry.java`
- Create: `src/main/java/org/example/smartcustomer/repository/ToolRegistryRepository.java`

- [ ] **Step 1: 创建ToolRegistry.java**

```java
package org.example.smartcustomer.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "tool_registry")
public class ToolRegistry {
    
    @Id
    @Column(length = 64)
    private String id;
    
    @Column(length = 100, nullable = false, unique = true)
    private String name;
    
    @Column(length = 500)
    private String description;
    
    @Column(name = "param_names", columnDefinition = "JSON")
    private String paramNames;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "tool_type", length = 30, nullable = false)
    private ToolType toolType;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", length = 10)
    private RiskLevel riskLevel = RiskLevel.LOW;
    
    @Column
    private Boolean enabled = true;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    
    public enum ToolType {
        LOG_QUERY, DATABASE, SERVICE_CONTROL, CONFIG_MANAGE, JIRA, BITBUCKET, API
    }
    
    public enum RiskLevel {
        LOW, MEDIUM, HIGH
    }
}
```

- [ ] **Step 2: 创建ToolRegistryRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.ToolRegistry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ToolRegistryRepository extends JpaRepository<ToolRegistry, String> {
    
    Optional<ToolRegistry> findByName(String name);
    
    List<ToolRegistry> findByEnabled(Boolean enabled);
    
    List<ToolRegistry> findByToolType(ToolRegistry.ToolType toolType);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/ToolRegistry.java src/main/java/org/example/smartcustomer/repository/ToolRegistryRepository.java
git commit -m "feat: add ToolRegistry entity and repository"
```

---

## Task 10: 创建ExecutionHistory实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/ExecutionHistory.java`
- Create: `src/main/java/org/example/smartcustomer/repository/ExecutionHistoryRepository.java`

- [ ] **Step 1: 创建ExecutionHistory.java**

```java
package org.example.smartcustomer.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "execution_history", indexes = {
    @Index(name = "idx_conversation", columnList = "conversation_id"),
    @Index(name = "idx_jira", columnList = "jira_id")
})
public class ExecutionHistory {
    
    @Id
    @Column(length = 64)
    private String id;
    
    @Column(name = "conversation_id", length = 64, nullable = false)
    private String conversationId;
    
    @Column(name = "jira_id", length = 50)
    private String jiraId;
    
    @Column(name = "task_graph_id", length = 64)
    private String taskGraphId;
    
    @Column(name = "step_id", length = 20)
    private String stepId;
    
    @Column(name = "tool_name", length = 100)
    private String toolName;
    
    @Column(columnDefinition = "JSON")
    private String params;
    
    @Column(columnDefinition = "JSON")
    private String result;
    
    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private ExecutionStatus status;
    
    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;
    
    @Column(name = "execution_time")
    private Long executionTime;
    
    @Column(name = "executed_by", length = 64)
    private String executedBy;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    
    public enum ExecutionStatus {
        PENDING, RUNNING, SUCCESS, FAILED, SKIPPED
    }
}
```

- [ ] **Step 2: 创建ExecutionHistoryRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.ExecutionHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ExecutionHistoryRepository extends JpaRepository<ExecutionHistory, String> {
    
    List<ExecutionHistory> findByConversationId(String conversationId);
    
    List<ExecutionHistory> findByJiraId(String jiraId);
    
    List<ExecutionHistory> findByStatus(ExecutionHistory.ExecutionStatus status);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/ExecutionHistory.java src/main/java/org/example/smartcustomer/repository/ExecutionHistoryRepository.java
git commit -m "feat: add ExecutionHistory entity and repository"
```

---

## Task 11: 创建JiraLabels实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/JiraLabels.java`
- Create: `src/main/java/org/example/smartcustomer/repository/JiraLabelsRepository.java`

- [ ] **Step 1: 创建JiraLabels.java**

```java
package org.example.smartcustomer.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "jira_labels", 
       indexes = {@Index(name = "idx_jira", columnList = "jira_id")},
       uniqueConstraints = {@UniqueConstraint(columnNames = {"jira_id", "label"})})
public class JiraLabels {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "jira_id", length = 50, nullable = false)
    private String jiraId;
    
    @Column(length = 100, nullable = false)
    private String label;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "label_type", length = 30, nullable = false)
    private LabelType labelType;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    
    public enum LabelType {
        PROBLEM_TYPE, ROOT_CAUSE, SOLUTION_TYPE, DIFFICULTY, TOOL
    }
}
```

- [ ] **Step 2: 创建JiraLabelsRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.JiraLabels;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface JiraLabelsRepository extends JpaRepository<JiraLabels, Long> {
    
    List<JiraLabels> findByJiraId(String jiraId);
    
    List<JiraLabels> findByLabel(String label);
    
    List<JiraLabels> findByLabelType(JiraLabels.LabelType labelType);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/JiraLabels.java src/main/java/org/example/smartcustomer/repository/JiraLabelsRepository.java
git commit -m "feat: add JiraLabels entity and repository"
```

---

## Task 12: 创建SimilarCase实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/SimilarCase.java`
- Create: `src/main/java/org/example/smartcustomer/repository/SimilarCaseRepository.java`

- [ ] **Step 1: 创建SimilarCase.java**

```java
package org.example.smartcustomer.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "similar_case", indexes = {
    @Index(name = "idx_source", columnList = "source_jira_id"),
    @Index(name = "idx_similar", columnList = "similar_jira_id")
})
public class SimilarCase {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "source_jira_id", length = 50, nullable = false)
    private String sourceJiraId;
    
    @Column(name = "similar_jira_id", length = 50, nullable = false)
    private String similarJiraId;
    
    @Column(name = "similarity_score", precision = 5, scale = 4)
    private BigDecimal similarityScore;
    
    @Column(name = "matched_tags", columnDefinition = "JSON")
    private String matchedTags;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
```

- [ ] **Step 2: 创建SimilarCaseRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.SimilarCase;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SimilarCaseRepository extends JpaRepository<SimilarCase, Long> {
    
    List<SimilarCase> findBySourceJiraId(String sourceJiraId);
    
    List<SimilarCase> findBySimilarJiraId(String similarJiraId);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/SimilarCase.java src/main/java/org/example/smartcustomer/repository/SimilarCaseRepository.java
git commit -m "feat: add SimilarCase entity and repository"
```

---

## Task 13: 创建OperationFlow实体和Repository

**Files:**
- Create: `src/main/java/org/example/smartcustomer/entity/OperationFlow.java`
- Create: `src/main/java/org/example/smartcustomer/repository/OperationFlowRepository.java`

- [ ] **Step 1: 创建OperationFlow.java**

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
@Table(name = "operation_flow", indexes = {
    @Index(name = "idx_operation_name", columnList = "operation_name"),
    @Index(name = "idx_document", columnList = "document_id")
})
public class OperationFlow {
    
    @Id
    @Column(length = 64)
    private String id;
    
    @Column(name = "operation_name", length = 100, nullable = false)
    private String operationName;
    
    @Column(columnDefinition = "JSON")
    private String keywords;
    
    @Column(length = 100)
    private String system;
    
    @Column(name = "steps_json", columnDefinition = "JSON")
    private String stepsJson;
    
    @Column(name = "api_list_json", columnDefinition = "JSON")
    private String apiListJson;
    
    @Column(name = "document_id", length = 64)
    private String documentId;
    
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private FlowStatus status = FlowStatus.ACTIVE;
    
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    
    public enum FlowStatus {
        ACTIVE, INACTIVE
    }
}
```

- [ ] **Step 2: 创建OperationFlowRepository.java**

```java
package org.example.smartcustomer.repository;

import org.example.smartcustomer.entity.OperationFlow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OperationFlowRepository extends JpaRepository<OperationFlow, String> {
    
    Optional<OperationFlow> findByOperationName(String operationName);
    
    List<OperationFlow> findByStatus(OperationFlow.FlowStatus status);
    
    List<OperationFlow> findByDocumentId(String documentId);
    
    List<OperationFlow> findBySystem(String system);
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/entity/OperationFlow.java src/main/java/org/example/smartcustomer/repository/OperationFlowRepository.java
git commit -m "feat: add OperationFlow entity and repository for flow matching"
```

---

## Task 14: 创建CodeFileIndex实体和Repository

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
git commit -m "feat: add CodeFileIndex entity and repository for local code indexing"
```

---

## Task 15: 创建测试目录和基础测试

**Files:**
- Create: `src/test/java/org/example/smartcustomer/entity/UserTest.java`

- [ ] **Step 1: 创建测试目录**

Run: `mkdir -p src/test/java/org/example/smartcustomer/entity`

- [ ] **Step 2: 创建UserTest.java**

```java
package org.example.smartcustomer.entity;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class UserTest {
    
    @Test
    void testUserCreation() {
        User user = new User();
        user.setId("user-001");
        user.setUsername("testuser");
        user.setPasswordHash("hashedpassword");
        user.setEmail("test@example.com");
        user.setRole(User.UserRole.USER);
        
        assertEquals("user-001", user.getId());
        assertEquals("testuser", user.getUsername());
        assertEquals("hashedpassword", user.getPasswordHash());
        assertEquals("test@example.com", user.getEmail());
        assertEquals(User.UserRole.USER, user.getRole());
    }
    
    @Test
    void testUserRoleEnum() {
        assertEquals(3, User.UserRole.values().length);
        assertEquals(User.UserRole.USER, User.UserRole.valueOf("USER"));
        assertEquals(User.UserRole.OPERATOR, User.UserRole.valueOf("OPERATOR"));
        assertEquals(User.UserRole.ADMIN, User.UserRole.valueOf("ADMIN"));
    }
}
```

- [ ] **Step 3: 运行测试验证**

Run: `mvn test -Dtest=UserTest`
Expected: Tests pass successfully

- [ ] **Step 4: 提交变更**

```bash
git add src/test/java/org/example/smartcustomer/entity/UserTest.java
git commit -m "test: add User entity test"
```

---

## Task 16: 验证完整框架可启动

**Files:**
- None

- [ ] **Step 1: 编译整个项目**

Run: `mvn clean compile`
Expected: BUILD SUCCESS

- [ ] **Step 2: 运行测试**

Run: `mvn test`
Expected: All tests pass

- [ ] **Step 3: 启动应用（使用H2测试数据库）**

创建测试配置 `src/test/resources/application-test.yml`:

```yaml
spring:
  datasource:
    url: jdbc:h2:mem:testdb
    driver-class-name: org.h2.Driver
  jpa:
    hibernate:
      ddl-auto: create-drop
```

Run: `mvn spring-boot:run -Dspring.profiles.active=test`
Expected: Application starts successfully on port 8080

- [ ] **Step 4: 最终提交**

```bash
git add .
git commit -m "feat: complete Phase 1 - basic framework setup"
git push origin main
```

---

## 验收标准

1. Maven依赖正确解析
2. 所有11个实体类创建完成（包含OperationFlow、CodeFileIndex）
3. 所有11个Repository接口创建完成（包含OperationFlowRepository、CodeFileIndexRepository）
4. 配置文件完整（主配置、开发配置、生产配置）
5. Spring Boot应用可启动
6. 数据库表自动创建（使用Hibernate ddl-auto=update）
7. 单元测试通过

---

## 下一阶段

完成本阶段后，进入 **Phase 2: 认证与用户模块**