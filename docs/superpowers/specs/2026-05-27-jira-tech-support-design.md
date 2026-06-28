---
name: jira-tech-support-system
description: 对话式Jira技术支持单自动化处理系统，支持意图识别、知识库检索、任务图编排、代码仓库分析
metadata:
  type: project
---

# Jira技术支持单自动化处理系统设计文档

## 一、项目概述

### 1.1 系统定位

本项目是一个**对话式Jira技术支持单自动化处理系统**，旨在通过AI能力自动分析和解决技术支持单，提升运维效率。

### 1.2 核心功能

1. **对话式交互**：用户通过Web聊天界面与系统对话，系统自动识别意图
2. **意图识别**：识别用户消息中的Jira单号、代码仓库地址、关键字等
3. **Jira单处理**：有Jira单号时，自动获取内容、分析问题、生成解决方案
4. **知识库问答**：无Jira单号时，根据关键字检索知识库，推荐处理方式
5. **任务图编排**：生成多步骤解决方案，支持并发执行和人工确认
6. **代码仓库分析**：访问Bitbucket代码仓库，分析代码定位问题
7. **标签管理**：处理完成后自动打标签，支持相似案例推荐

### 1.3 技术栈

| 组件 | 技术 | 版本 | 用途 |
|------|------|------|------|
| 框架 | Spring Boot | 3.2.x | 应用框架 |
| AI框架 | Spring AI Alibaba | 0.8.x | AI能力集成 |
| 大模型 | 通义千问 | qwen-plus | 对话生成、问题分析 |
| 向量数据库 | Milvus | 2.3+ | RAG知识库存储 |
| 关系数据库 | MySQL | 8.0+ | 业务数据存储 |
| 认证 | Spring Security + JWT | - | 用户认证 |
| 流式通信 | SSE (Server-Sent Events) | - | 流式对话 |
| 代码仓库 | 本地代码库索引 | - | 代码分析 |

---

## 二、系统架构

### 2.1 整体架构图

```
┌─────────────────────────────────────────────────────────────────┐
│                         前端层                                   │
│  ┌─────────────────┐    ┌─────────────────────────────────┐   │
│  │  Web聊天界面     │    │   REST API (供外部系统调用)      │   │
│  │  (HTML/SSE)     │    │   (第三方集成)                    │   │
│  └────────┬────────┘    └──────┬──────────────────────────┘   │
└───────────┼─────────────────────┼──────────────────────────────┘
            │ HTTP/SSE            │ HTTP
            ▼                     ▼
┌─────────────────────────────────────────────────────────────────┐
│                      Spring Boot 应用                            │
│  ┌──────────────────────────────────────────────────────────┐   │
│  │                    Controller层                           │   │
│  │  ChatController │ KnowledgeController │ AuthController  │   │
│  └────────┬─────────────────┬─────────────────┬─────────────┘   │
│           │                 │                 │                  │
│  ┌────────▼─────────────────▼─────────────────▼─────────────┐   │
│  │                    Service层                              │   │
│  │  ┌────────────┐  ┌────────────┐  ┌────────────────────┐  │   │
│  │  │ChatService │  │RagService  │  │IntegrationService  │  │   │
│  │  │(流式对话)   │  │(检索增强)  │  │(对接现有系统)      │  │   │
│  │  └─────┬──────┘  └─────┬──────┘  └────────┬───────────┘  │   │
│  │        │               │                  │              │   │
│  │  ┌─────▼───────────────▼──────────────────▼───────────┐  │   │
│  │  │         KnowledgeService (知识库管理)              │  │   │
│  │  └────────────────────────────────────────────────────┘  │   │
│  └──────────────────────────────────────────────────────────┘   │
│                              │                                   │
│  ┌───────────────────────────▼──────────────────────────────┐   │
│  │                  Repository层 (数据访问)                  │   │
│  │   UserRepository │ ConversationRepository │ DocumentRepo │   │
│  └──────────────────────────────────────────────────────────┘   │
└──────────────────────────────────────────────────────────────────┘
            │                              │              │
            ▼                              ▼              ▼
┌───────────────────┐          ┌────────────────┐  ┌──────────────┐esc/
│   MySQL数据库      │          │  Milvus向量库   │  │ 通义千问API  │
│ (用户/会话/文档)   │          │  (RAG向量存储)  │  │ (大模型服务) │
└───────────────────┘          └────────────────┘  └──────────────┘
                                                            │
                                                            ▼
                                                 ┌──────────────────┐
                                                 │  现有业务系统API  │
                                                 │ (订单/用户/工单) │
                                                 │  本地代码库索引   │
                                                 │  Jira REST API   │
                                                 └──────────────────┘
```

### 2.2 核心业务流程

```
用户对话 → 意图识别 → 分支处理 → 标签管理 → 相似案例推荐
                │
        ┌───────┴───────┐
        │               │
   有Jira单号       无Jira单号
        │               │
        ▼               ▼
  Jira单处理流程    知识库问答流程
        │               │
        │               │
        ▼               ▼
  获取Jira内容     检索知识库
  分析问题         匹配历史案例
  查询知识库       生成推荐回答
  查找相似案例
  生成解决方案
  展示方案(带选框)
  人工确认执行
  自动执行
  结果回写Jira
  打标签
```

---

## 三、项目结构

```
tuniu-jira/
├── pom.xml                          # Maven配置
├── src/main/java/org/example/
│   ├── smartcustomer/               # 智能客服模块
│   │   ├── config/                  # 配置类
│   │   │   ├── AiConfig.java        # Spring AI配置
│   │   │   ├── MilvusConfig.java    # 向量数据库配置
│   │   │   ├── SecurityConfig.java   # Spring Security配置
│   │   │   ├── CorsConfig.java       # 跨域配置
│   │   │   └── LocalCodeConfig.java  # 本地代码库配置
│   │   │
│   │   ├── controller/              # 控制器层
│   │   │   ├── ChatController.java   # 对话接口（流式）
│   │   │   ├── KnowledgeController.java # 知识库管理
│   │   │   ├── AuthController.java   # 认证接口
│   │   │   ├── UserController.java   # 用户管理
│   │   │   └── ExecutionController.java # 执行管理
│   │   │
│   │   ├── service/                 # 业务服务层
│   │   │   ├── ChatService.java      # 对话服务
│   │   │   ├── KnowledgeService.java # 知识库服务
│   │   │   ├── RagService.java       # RAG检索增强
│   │   │   ├── UserService.java      # 用户服务
│   │   │   ├── JiraService.java      # Jira集成服务
│   │   │   ├── LocalCodeService.java # 本地代码库服务
│   │   │   ├── IntentAnalyzer.java   # 意图识别服务
│   │   │   ├── TaskGraphExecutor.java # 任务图执行引擎
│   │   │   ├── TaskPlannerService.java # 任务规划服务
│   │   │   ├── LabelService.java     # 标签管理服务
│   │   │   ├── DocumentParseService.java # 文档解析服务
│   │   │   ├── FlowMatchingService.java # 流程匹配服务
│   │   │   ├── FlowToTaskGraphConverter.java # 流程转换服务
│   │   │   ├── InputParamResolver.java # 参数解析服务
│   │   │   ├── TechSupportProcessService.java # 技术支持主流程服务
│   │   │   ├── JiraCaseStorageService.java # Jira案例入库服务
│   │   │   └── SimilarCaseRecommendService.java # 相似案例推荐服务
│   │   │
│   │   ├── repository/              # 数据访问层
│   │   │   ├── UserRepository.java
│   │   │   ├── ConversationRepository.java
│   │   │   ├── MessageRepository.java
│   │   │   ├── DocumentRepository.java
│   │   │   ├── ExecutionStepRepository.java
│   │   │   ├── ToolRegistryRepository.java
│   │   │   ├── ExecutionHistoryRepository.java
│   │   │   ├── JiraLabelsRepository.java
│   │   │   ├── SimilarCaseRepository.java
│   │   │   └── OperationFlowRepository.java
│   │   │
│   │   ├── entity/                  # 实体类
│   │   │   ├── User.java
│   │   │   ├── Conversation.java
│   │   │   ├── Message.java
│   │   │   ├── KnowledgeDocument.java
│   │   │   ├── ExecutionStep.java
│   │   │   ├── ToolRegistry.java
│   │   │   ├── ExecutionHistory.java
│   │   │   ├── JiraLabels.java
│   │   │   ├── SimilarCase.java
│   │   │   └── OperationFlow.java
│   │   │
│   │   ├── dto/                     # 数据传输对象
│   │   │   ├── ChatRequest.java
│   │   │   ├── ChatResponse.java
│   │   │   ├── KnowledgeUploadRequest.java
│   │   │   ├── ExecutionConfirmRequest.java
│   │   │   ├── Intent.java
│   │   │   ├── TaskGraph.java
│   │   │   ├── AgentTask.java
│   │   │   ├── GraphExecutionResult.java
│   │   │   ├── OperationFlowDto.java
│   │   │   ├── StepDefinition.java
│   │   │   ├── ParamDefinition.java
│   │   │   ├── DataSourceDefinition.java
│   │   │   ├── ExecutionContext.java
│   │   │   └── SimilarCaseResult.java  # 相似案例结果DTO
│   │   │
│   │   ├── tools/                   # 工具定义
│   │   │   ├── LocalCodeTools.java   # 本地代码库工具
│   │   │   ├── JiraTools.java        # Jira操作工具
│   │   │   ├── LogQueryTools.java    # 日志查询工具
│   │   │   ├── DatabaseTools.java    # 数据库操作工具
│   │   │   ├── ServiceControlTools.java # 服务控制工具
│   │   │   ├── ConfigManageTools.java # 配置管理工具
│   │   │   ├── ApiCallTools.java     # API调用工具
│   │   │   └── ToolScanner.java      # 工具扫描注册器
│   │   │
│   │   ├── client/                  # 外部客户端
│   │   │   ├── LocalCodeClient.java  # 本地代码库客户端
│   │   │   ├── JiraClient.java       # Jira API客户端
│   │   │   └── MilvusClient.java     # Milvus客户端
│   │   │
│   │   ├── security/                # 安全相关
│   │   │   ├── JwtUtils.java
│   │   │   ├── JwtFilter.java
│   │   │   └── UserDetailsServiceImpl.java
│   │   │
│   │   ├── exception/               # 异常处理
│   │   │   ├── GlobalExceptionHandler.java
│   │   │   ├── BusinessException.java
│   │   │   ├── JiraAccessException.java
│   │   │   ├── LocalCodeAccessException.java # 本地代码库访问异常
│   │   │   ├── ToolExecutionException.java
│   │   │   ├── TaskGraphException.java
│   │   │   ├── MilvusException.java
│   │   │   └── AIModelException.java
│   │   │
│   │   ├── logger/                  # 日志埋点
│   │   │   ├── ToolExecutionLogger.java
│   │   │   ├── ConversationLogger.java
│   │   │   ├── KnowledgeLogger.java
│   │   │   └── TaskGraphLogger.java
│   │   │
│   │   └── annotation/              # 自定义注解
│   │   │   └── Tool.java            # 工具注解
│   │   │
│   └── Application.java             # 启动类
│
├── src/main/resources/
│   ├── application.yml              # 主配置文件
│   ├── application-dev.yml          # 开发环境配置
│   ├── application-prod.yml         # 生产环境配置
│   ├── application-test.yml         # 测试环境配置
│   ├── logback-spring.xml           # 日志配置
│   └── prompts/                     # 提示词模板
│       ├── intent-analysis.st       # 意图识别提示词
│       ├── task-planning.st         # 任务规划提示词
│       ├── document-parse.st        # 文档解析提示词（提取操作流程）
│       ├── flow-matching.st         # 流程匹配提示词
│       ├── param-resolve.st         # 参数解析提示词
│       └── solution-generate.st     # 方案生成提示词
│
├── src/test/java/org/example/smartcustomer/
│   ├── tools/                       # 工具测试
│   ├── service/                     # 服务测试
│   ├── integration/                 # 集成测试
│   └── e2e/                         # E2E测试
│
├── docs/
│   └── superpowers/
│       └── specs/
│           └── 2026-05-27-jira-tech-support-design.md
│
├── plans/                           # 实现计划目录
│
└── docker-compose.yml               # Docker部署配置
```

---

## 四、核心功能模块设计

### 4.1 意图识别模块

**功能：** 分析用户消息，提取Jira单号、代码类名/方法名、关键字等关键信息。

**识别内容：**
- Jira单号：正则匹配 `([A-Z]+-\\d+)`
- 类名：正则匹配类名模式（大驼峰命名）
- 方法名：正则匹配 `([A-Za-z][A-Za-z0-9]*)\\.([A-Za-z][A-Za-z0-9]*)\\(\\)` 如 `UserService.checkUser()`
- 问题关键字：数据库、服务、API、空指针、超时等
- 操作名称：退票、改签、退款等

**输出结构：**
```java
public class Intent {
    private boolean hasJiraId;
    private String jiraId;
    private boolean hasCodeReference;    // 是否有代码引用
    private String className;            // 类名（如UserService）
    private String methodName;           // 方法名（如checkUser）
    private List<String> keywords;
    private String problemType;          // 问题类型（空指针、超时等）
    private String operationName;        // 操作名称（退票、改签等）
}
```

### 4.2 有Jira单号场景处理流程

```
1. 获取Jira单内容（通过Jira REST API）
2. 提取关键信息（问题描述、错误日志、附件、订单号等）
3. 【新增】检索相似历史案例（向量相似度匹配）
4. 【新增】展示相似案例供参考（显示Jira号、问题类型、解决方案摘要）
5. 从用户输入/Jira内容中识别操作名称（如"退票"、"改签"）
6. 流程匹配（FlowMatchingService）：
   - 精确匹配：operation_name直接匹配
   - 向量匹配：相似度检索
   - 关键字匹配：keywords字段匹配
7. 构建执行上下文（从Jira附件提取参数）
8. 转换为TaskGraph（FlowToTaskGraphConverter）
9. 展示方案界面（每步骤带选框）
10. 人工勾选确认
11. 自动执行已选步骤（TaskGraphExecutor）
12. 结果回写Jira（添加评论、更新状态）
13. 自动打标签（问题类型、解决方式、难度）
14. 【新增】案例入库（存入向量库jira_cases，供后续相似案例检索）
```

### 4.3 无Jira单号场景处理流程

```
1. 问题特征提取（关键字、问题类型）
2. 知识库检索（向量相似度 + 关键字匹配）
3. 匹配历史Jira案例（标签匹配）
4. 生成推荐回答（列出可能的处理方式）
5. 展示相似案例供参考
6. 提示用户提供Jira单号以进一步处理
```

### 4.4 任务图编排模块

**核心组件：**

1. **TaskGraph** - 任务图定义（DAG结构）
2. **TaskGraphExecutor** - 任务图执行引擎
3. **TaskPlannerService** - 任务规划服务（大模型生成任务图）

**执行策略：**
- 同一层无依赖任务并发执行
- 跨层任务串行执行
- 支持人工确认节点
- 支持失败任务跳过后续依赖任务

**执行流程：**
```
生成任务图 → 验证无循环依赖 → 分层解析 → 
逐层执行（并发） → 等待人工确认节点 → 继续执行 → 汇总结果
```

### 4.5 知识库管理模块

**知识来源：**
1. 运维文档（PDF、Word、TXT、MD）
2. 历史Jira处理案例
3. 操作流程文档（描述退票、改签等业务流程）

**处理流程：**
```
上传文档 → 大模型智能解析 → 提取操作流程定义 → 
存储到MySQL(operation_flow表) → 向量化存入Milvus → 
生成operation_flows和operation_steps向量
```

**文档解析流程：**
```
上传操作流程文档 → DocumentParseService解析 → 
提取operation_name、keywords、steps_json → 
保存到MySQL operation_flow表 → 
生成流程向量存入operation_flows集合 → 
生成步骤向量存入operation_steps集合
```

**分类体系：**
- 操作类型：MANUAL_PAGE、API_CALL、COMMAND_EXEC、MANUAL_DECISION
- 风险等级：低、中、高
- 执行环境：生产、测试、开发

**检索策略：**
- 精确匹配：operation_name字段直接匹配（优先）
- 向量相似度检索：语义匹配（fallback）
- 关键字精确匹配：keywords字段匹配
- 混合检索 + 综合排序

### 4.6 本地代码库分析模块

**设计思路：** 维护一个本地代码库索引，用户输入类名、方法名或代码关键词时，从本地代码库查找并读取相关代码文件进行分析。

**核心功能：**

#### LocalCodeConfig - 本地代码库配置

```yaml
local-code:
  base-path: /path/to/code/repository  # 本地代码库根路径
  index-file: code-index.json           # 代码索引文件
  file-extensions: [java, xml, yml, properties]  # 支持的文件类型
  auto-refresh: true                    # 自动刷新索引
  refresh-interval: 3600                # 刷新间隔(秒)
```

#### CodeFileIndex - 代码文件索引

存储在MySQL表中，维护代码文件列表：

```sql
CREATE TABLE code_file_index (
    id VARCHAR(64) PRIMARY KEY,
    file_path VARCHAR(500) NOT NULL,      -- 文件相对路径
    file_name VARCHAR(200) NOT NULL,      -- 文件名
    file_type VARCHAR(50),                 -- 文件类型(java/xml/yml)
    package_name VARCHAR(200),             -- Java包名
    class_name VARCHAR(200),               -- 类名
    method_list JSON,                      -- 方法列表
    size BIGINT,                           -- 文件大小
    last_modified TIMESTAMP,               -- 最后修改时间
    status ENUM('ACTIVE', 'DELETED') DEFAULT 'ACTIVE',
    INDEX idx_class_name (class_name),
    INDEX idx_file_path (file_path)
);
```

#### LocalCodeClient - 本地代码库客户端

```java
@Component
public class LocalCodeClient {
    
    // 搜索文件（按类名、文件名）
    public List<CodeFileInfo> searchFiles(String keyword);
    
    // 读取文件内容
    public String readFileContent(String filePath);
    
    // 搜索代码内容（grep式搜索）
    public List<CodeSearchResult> grepCode(String keyword);
    
    // 刷新索引
    public void refreshIndex();
    
    // 分析方法
    public MethodAnalysis analyzeMethod(String className, String methodName);
}
```

#### LocalCodeService - 本地代码库服务

```java
@Service
public class LocalCodeService {
    
    // 查找类文件
    public CodeFileInfo findClassFile(String className);
    
    // 查找包含某方法的文件
    public List<CodeSearchResult> findMethodUsage(String methodName);
    
    // 读取并分析代码
    public CodeAnalysisResult analyzeCode(String filePath, String focusPoint);
    
    // 搜索关键词在代码中的出现
    public List<CodeSearchResult> searchKeyword(String keyword);
    
    // 定位问题代码（结合错误信息）
    public ProblemLocation locateProblem(String className, String errorHint);
}
```

#### LocalCodeTools - 工具定义

```java
@Component
public class LocalCodeTools {
    
    @Tool(name = "findCodeFile", description = "查找代码文件", paramNames = {"className"})
    public CodeFileInfo findCodeFile(String className);
    
    @Tool(name = "readCodeFile", description = "读取代码文件内容", paramNames = {"filePath"})
    public String readCodeFile(String filePath);
    
    @Tool(name = "searchCodeKeyword", description = "搜索代码关键词", paramNames = {"keyword"})
    public List<CodeSearchResult> searchCodeKeyword(String keyword);
    
    @Tool(name = "analyzeMethod", description = "分析方法代码", paramNames = {"className", "methodName"})
    public MethodAnalysis analyzeMethod(String className, String methodName);
    
    @Tool(name = "locateError", description = "定位错误代码位置", paramNames = {"className", "errorHint"})
    public ProblemLocation locateError(String className, String errorHint);
}
```

**代码索引维护流程：**
```
启动时加载索引 → 配置文件指定路径 → 扫描代码文件 → 
提取类名/方法名 → 存入MySQL索引 → 定时刷新（可选）
```

**用户使用场景：**
```
用户输入: "UserService.checkUser()方法有问题，报空指针异常"

1. 意图识别 → 提取类名UserService、方法名checkUser、错误空指针
2. 查找代码文件 → findCodeFile("UserService") → 返回文件路径
3. 读取代码 → readCodeFile(filePath) → 返回源码内容
4. 分析方法 → analyzeMethod("UserService", "checkUser") → 定位方法位置
5. 定位错误 → locateError("UserService", "空指针") → 分析可能的问题行
6. 结合知识库 → 查找类似问题的解决方案
7. 生成TaskGraph → 提供修复建议
```

### 4.7 流程匹配与任务生成模块

**核心机制：** 用户输入操作名称（如"退票"），系统通过operation_name精确匹配或向量相似度匹配，从向量库中找到对应的操作流程，转换为可执行的TaskGraph。

**匹配策略：**
1. **精确匹配优先**：通过operation_name字段直接匹配（如用户说"退票"，匹配operation_name="退票"的流程）
2. **向量相似度匹配**：当精确匹配失败时，将用户输入向量化后在operation_flows集合中检索
3. **关键字匹配**：通过keywords字段进行关键字匹配

**数据存储：**
- MySQL存储流程定义元数据（operation_flow表）
- Milvus存储流程向量（operation_flows集合）和步骤向量（operation_steps集合）

**核心服务：**

#### DocumentParseService - 文档解析服务
解析自然语言文档，提取结构化流程定义。

```java
@Service
public class DocumentParseService {
    // 调用大模型解析文档
    public OperationFlow parseDocument(String documentContent) {
        // 提取operation_name、keywords、steps等
    }
}
```

**解析输出结构：**
```json
{
  "operation_name": "退票",
  "keywords": ["退款", "取消订单", "退票"],
  "system": "订单系统",
  "steps": [
    {
      "stepNum": 1,
      "name": "查询订单信息",
      "tool": "queryOrder",
      "params": [
        {"name": "orderId", "dataSource": {"type": "context", "source": "jira_attachment"}}
      ],
      "needConfirm": false
    },
    {
      "stepNum": 2,
      "name": "检查退票条件",
      "tool": "checkRefundCondition",
      "dependsOn": [1],
      "params": [
        {"name": "orderInfo", "dataSource": {"type": "step_output", "source": "step_1"}}
      ],
      "needConfirm": true
    }
  ],
  "apiList": ["queryOrder", "checkRefundCondition", "processRefund"]
}
```

#### FlowMatchingService - 流程匹配服务

```java
@Service
public class FlowMatchingService {
    // 精确匹配（优先）
    public OperationFlow matchByOperationName(String operationName) {
        // 从MySQL查询 operation_name = operationName
    }
    
    // 向量相似度匹配
    public List<OperationFlow> matchByVectorSimilarity(String query, int topK) {
        // 查询向量，在Milvus中检索
    }
    
    // 关键字匹配
    public List<OperationFlow> matchByKeywords(List<String> keywords) {
        // 通过keywords字段匹配
    }
    
    // 混合匹配
    public OperationFlow matchOperation(String userInput) {
        // 1. 精确匹配优先
        // 2. 向量匹配fallback
        // 3. 关键字匹配补充
    }
}
```

#### FlowToTaskGraphConverter - 流程转换服务

```java
@Service
public class FlowToTaskGraphConverter {
    // 将OperationFlow转换为TaskGraph
    public TaskGraph convert(OperationFlow flow, Map<String, Object> context) {
        // 解析steps_json
        // 解析依赖关系（dependsOn）
        // 解析参数来源（dataSource）
        // 构建TaskGraph DAG
    }
}
```

**依赖解析：**
- 无dependsOn：属于第一层，可立即执行
- dependsOn=[1,2]：依赖步骤1和2完成后才能执行
- 分层执行：同一层无依赖任务并发执行

#### InputParamResolver - 参数解析服务

```java
@Service
public class InputParamResolver {
    // 解析步骤输入参数
    public Map<String, Object> resolveParams(
        List<ParamDefinition> paramDefs,
        ExecutionContext context
    ) {
        Map<String, Object> params = new HashMap<>();
        for (ParamDefinition def : paramDefs) {
            switch (def.dataSource.type) {
                case "context":
                    params.put(def.name, resolveFromContext(def.dataSource.source, context));
                    break;
                case "user_input":
                    params.put(def.name, resolveFromUserInput(def.dataSource.source, context));
                    break;
                case "step_output":
                    params.put(def.name, resolveFromStepOutput(def.dataSource.source, context));
                    break;
            }
        }
        return params;
    }
    
    // 从jira_attachment提取
    private Object resolveFromContext(String source, ExecutionContext context) {
        if ("jira_attachment".equals(source)) {
            return context.getJiraAttachment();
        }
        if ("current_user".equals(source)) {
            return context.getCurrentUser();
        }
        // ...
    }
}
```

**参数来源类型：**
| dataSource.type | dataSource.source | 说明 |
|----------------|------------------|------|
| context | jira_attachment | 从Jira附件中提取（如订单号） |
| context | current_user | 当前登录用户信息 |
| user_input | manual_input | 需要人工输入（如确认金额） |
| step_output | step_1 | 前序步骤的输出结果 |

#### TechSupportProcessService - 技术支持流程服务

```java
@Service
public class TechSupportProcessService {
    // 主处理流程
    public void process(ChatRequest request, SSEEmitter emitter) {
        // 1. 意图识别
        Intent intent = intentAnalyzer.analyze(request.getMessage());
        
        // 2. 获取Jira内容（如果有Jira单号）
        JiraContent jiraContent = null;
        if (intent.hasJiraId()) {
            jiraContent = jiraService.getContent(intent.getJiraId());
        }
        
        // 3. 流程匹配
        OperationFlow flow = flowMatchingService.matchOperation(
            extractOperationName(intent, jiraContent)
        );
        
        // 4. 构建执行上下文
        ExecutionContext context = buildContext(jiraContent, request);
        
        // 5. 转换为TaskGraph
        TaskGraph taskGraph = flowToTaskGraphConverter.convert(flow, context);
        
        // 6. 展示方案（SSE流式输出）
        sendSolutionToUser(taskGraph, emitter);
        
        // 7. 等待人工确认
        // 8. 执行
        // 9. 结果回写
    }
    
    // 从意图和Jira内容中提取操作名称
    private String extractOperationName(Intent intent, JiraContent jira) {
        // 从用户输入中提取关键词
        // 从Jira标题/描述中提取
        // 返回最可能的操作名称
    }
}
```

**完整匹配流程：**
```
用户输入: "帮我处理这个退票单，JIRA-123"

1. 意图识别 → 提取"退票"关键字 + JIRA-123
2. 获取Jira内容 → 订单号: 12345, 用户: 张三
3. 流程匹配 → operation_name="退票" 精确匹配成功
4. 构建上下文 → orderId=12345(从附件), currentUser=张三
5. 转换TaskGraph → 
   Step1(queryOrder): params.orderId=12345
   Step2(checkCondition): params.orderInfo=step1.output
   Step3(processRefund): dependsOn=[2]
6. 展示方案 → SSE输出带确认框
7. 用户勾选 → 确认执行Step1、Step3
8. 执行 → TaskGraphExecutor
9. 回写Jira → 添加评论、打标签"退票-已完成"
```

---

## 五、数据库设计

### 5.1 MySQL表结构

```sql
-- 用户表
CREATE TABLE user (
    id VARCHAR(64) PRIMARY KEY,
    username VARCHAR(100) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    email VARCHAR(200),
    role ENUM('user', 'operator', 'admin') DEFAULT 'user',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

-- 会话表
CREATE TABLE conversation (
    id VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    jira_id VARCHAR(50),
    title VARCHAR(200),
    status ENUM('active', 'completed', 'pending') DEFAULT 'active',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_user (user_id),
    INDEX idx_jira (jira_id)
);

-- 消息表
CREATE TABLE message (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id VARCHAR(64) NOT NULL,
    role ENUM('user', 'assistant', 'system') NOT NULL,
    content TEXT NOT NULL,
    message_type ENUM('text', 'solution', 'execution_result', 'intent') DEFAULT 'text',
    metadata JSON,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_conversation (conversation_id, created_at)
);

-- 知识库文档表
CREATE TABLE knowledge_document (
    id VARCHAR(64) PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    content TEXT,
    keywords JSON,
    tags JSON,
    problem_type VARCHAR(100),
    file_path VARCHAR(500),
    file_type VARCHAR(50),
    status ENUM('pending', 'parsed', 'vectorized', 'active') DEFAULT 'pending',
    author VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

-- 执行步骤表
CREATE TABLE execution_step (
    id VARCHAR(64) PRIMARY KEY,
    document_id VARCHAR(64) NOT NULL,
    step_id VARCHAR(20),
    section_title VARCHAR(200),
    action VARCHAR(500),
    operation_type ENUM('MANUAL_PAGE', 'API_CALL', 'COMMAND_EXEC', 'MANUAL_DECISION') NOT NULL,
    tool_name VARCHAR(100),
    params JSON,
    risk_level ENUM('低', '中', '高') DEFAULT '低',
    need_confirm BOOLEAN DEFAULT false,
    auto_execute BOOLEAN DEFAULT false,
    notes TEXT,
    original_text TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 工具注册表
CREATE TABLE tool_registry (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(100) NOT NULL UNIQUE,
    description VARCHAR(500),
    param_names JSON,
    tool_type ENUM('log_query', 'database', 'service_control', 'config_manage', 'jira', 'bitbucket', 'api') NOT NULL,
    risk_level ENUM('低', '中', '高') DEFAULT '低',
    enabled BOOLEAN DEFAULT true,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 执行历史表
CREATE TABLE execution_history (
    id VARCHAR(64) PRIMARY KEY,
    conversation_id VARCHAR(64) NOT NULL,
    jira_id VARCHAR(50),
    task_graph_id VARCHAR(64),
    step_id VARCHAR(20),
    tool_name VARCHAR(100),
    params JSON,
    result JSON,
    status ENUM('pending', 'running', 'success', 'failed', 'skipped') NOT NULL,
    error_message TEXT,
    execution_time BIGINT,
    executed_by VARCHAR(64),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_conversation (conversation_id),
    INDEX idx_jira (jira_id)
);

-- Jira标签表
CREATE TABLE jira_labels (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    jira_id VARCHAR(50) NOT NULL,
    label VARCHAR(100) NOT NULL,
    label_type ENUM('problem_type', 'root_cause', 'solution_type', 'difficulty', 'tool') NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_jira (jira_id),
    UNIQUE KEY unique_jira_label (jira_id, label)
);

-- 操作流程定义表
CREATE TABLE operation_flow (
    id VARCHAR(64) PRIMARY KEY,
    operation_name VARCHAR(100) NOT NULL COMMENT '操作名称，如退票、改签',
    keywords JSON COMMENT '关键字列表，用于匹配',
    system VARCHAR(100) COMMENT '所属系统',
    steps_json JSON COMMENT '完整的步骤定义，包含stepNum、name、tool、params、dependsOn、needConfirm',
    api_list_json JSON COMMENT '涉及的API列表',
    document_id VARCHAR(64) COMMENT '来源文档ID',
    status ENUM('ACTIVE', 'INACTIVE') DEFAULT 'ACTIVE',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_operation_name (operation_name),
    INDEX idx_document (document_id)
);

-- 代码文件索引表
CREATE TABLE code_file_index (
    id VARCHAR(64) PRIMARY KEY,
    file_path VARCHAR(500) NOT NULL COMMENT '文件相对路径',
    file_name VARCHAR(200) NOT NULL COMMENT '文件名',
    file_type VARCHAR(50) COMMENT '文件类型(java/xml/yml/properties)',
    package_name VARCHAR(200) COMMENT 'Java包名',
    class_name VARCHAR(200) COMMENT '类名',
    method_list JSON COMMENT '方法列表',
    content_hash VARCHAR(64) COMMENT '内容哈希',
    size BIGINT COMMENT '文件大小',
    last_modified TIMESTAMP COMMENT '最后修改时间',
    status ENUM('ACTIVE', 'DELETED') DEFAULT 'ACTIVE',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_class_name (class_name),
    INDEX idx_file_path (file_path),
    INDEX idx_package (package_name)
);
```

### 5.2 Milvus向量库设计

**Collection 1: knowledge_docs**
- 字段：id、embedding(1536维)、title、keywords、tags、problem_type、document_id
- 索引：IVF_FLAT，度量：COSINE

**Collection 2: jira_cases**
- 字段：id、embedding(1536维)、jira_id、title、problem_summary、solution_summary、tags、status

**Collection 3: operation_flows**（操作流程向量）
- 字段：id、embedding(1536维)、operation_name、keywords、system、flow_id
- 用途：整体流程的向量索引，用于操作名称匹配
- 索引：IVF_FLAT，度量：COSINE
- 说明：将operation_name + keywords组合生成向量，用于精确匹配失败后的向量相似度检索

**Collection 4: operation_steps**（步骤向量）
- 字段：id、embedding(1536维)、step_name、step_description、tool_name、flow_id、step_num
- 用途：单个步骤的向量索引，用于步骤级别的匹配
- 索引：IVF_FLAT，度量：COSINE
- 说明：当整体流程匹配失败时，可尝试匹配单个步骤组装流程

---

## 六、前端界面设计

### 6.1 主界面布局
- 左侧：会话列表（按日期分组）
- 右侧：对话区域（流式输出）
- 底部：消息输入框

### 6.2 解决方案展示界面
- 展示执行依赖关系图
- 步骤列表（每步骤带选框）
- 显示：类型、工具、风险、参数预览
- 支持全选低风险、全选可自动执行

### 6.3 执行进度界面
- 总进度条
- 每步骤执行状态（成功/失败/跳过/等待）
- 展示执行结果详情
- 人工决策节点展示结果汇总和确认按钮

### 6.4 知识库管理界面
- 文档列表（显示解析状态、步骤统计）
- 文档导入（拖拽上传或手动录入）
- 解析结果预览（分类展示）
- 人工确认后导入

---

## 七、配置设计

### 7.1 主配置 (application.yml)

```yaml
server:
  port: 8080

spring:
  ai:
    alibaba:
      dashscope:
        api-key: ${DASHSCOPE_API_KEY}
        model: qwen-plus
        stream: true
        embedding:
          model: text-embedding-v2
          dimension: 1536

milvus:
  host: localhost
  port: 19530
  database: tech_support

jira:
  base-url: ${JIRA_BASE_URL}
  username: ${JIRA_USERNAME}
  password: ${JIRA_PASSWORD}

local-code:
  base-path: ${LOCAL_CODE_PATH:/path/to/code}
  index-file: code-index.json
  file-extensions: [java, xml, yml, properties, json]
  auto-refresh: true
  refresh-interval: 3600

task-graph:
  executor:
    thread-pool-size: 10
    max-concurrent-tasks: 5
    timeout: 60000

knowledge:
  upload:
    max-file-size: 50MB
    allowed-types: [pdf, md, txt, docx, json, yaml]
  vectorization:
    chunk-size: 500
    top-k: 5
    similarity-threshold: 0.7
```

---

## 八、错误处理与日志

### 8.1 异常分类
- BusinessException - 业务异常
- JiraAccessException - Jira访问异常
- LocalCodeAccessException - 本地代码库访问异常
- ToolExecutionException - 工具执行异常
- TaskGraphException - 任务图执行异常
- MilvusException - 向量库异常
- AIModelException - 大模型API异常

### 8.2 日志分类
- app.log - 应用日志
- tool-execution.log - 工具执行日志
- ai-conversation.log - AI对话日志
- error.log - 错误日志（单独保存）

---

## 九、测试策略

### 9.1 测试分层
- 单元测试：工具类、服务类测试
- 集成测试：Jira API、Milvus、对话流程测试
- E2E测试：完整用户场景测试

### 9.2 测试覆盖
- 意图识别测试（有Jira、无Jira、有代码仓库）
- 任务图执行测试（并发、依赖失败）
- 工具测试（Bitbucket、Jira）
- 知识库测试（检索、向量化）

---

## 十、部署方案

### 10.1 Docker部署
- 应用服务容器
- MySQL容器
- Milvus容器（依赖etcd、minio）
- 环境变量配置

### 10.2 环境配置
- 开发环境：application-dev.yml
- 生产环境：application-prod.yml
- 测试环境：application-test.yml

---

## 十二、Jira案例入库与相似案例推荐

### 12.1 Jira案例入库流程

处理完Jira单后，系统自动将案例存入向量库，供后续相似案例检索使用。

**入库时机：** TaskGraph执行完成且状态更新为"已解决"后

**入库内容：**
```json
{
  "jira_id": "PROJ-123",
  "title": "退票流程订单查询失败",
  "problem_summary": "调用queryOrder接口返回空数据",
  "solution_summary": "检查订单号格式，增加校验逻辑",
  "problem_type": "数据校验",
  "solution_type": "代码修复",
  "difficulty": "低",
  "tools_used": ["queryOrder", "checkRefundCondition"],
  "execution_time": "15分钟",
  "tags": ["退票", "订单查询", "数据校验"]
}
```

**JiraCaseStorageService：**

```java
@Service
public class JiraCaseStorageService {
    
    private final JiraService jiraService;
    private final MilvusClient milvusClient;
    private final RagService ragService;
    private final JiraLabelsRepository labelsRepository;
    
    /**
     * Jira案例入库
     */
    public void storeJiraCase(String jiraId, TaskGraph taskGraph, 
                               GraphExecutionResult result) {
        // 1. 获取Jira内容
        JiraContent jira = jiraService.getContent(jiraId);
        
        // 2. 生成摘要
        String problemSummary = generateProblemSummary(jira);
        String solutionSummary = generateSolutionSummary(taskGraph, result);
        
        // 3. 生成向量
        String combinedText = jira.getTitle() + " " + problemSummary + " " + solutionSummary;
        List<Float> embedding = ragService.generateEmbedding(combinedText);
        
        // 4. 存入Milvus jira_cases集合
        Map<String, Object> data = new HashMap<>();
        data.put("id", jiraId);
        data.put("embedding", embedding);
        data.put("jira_id", jiraId);
        data.put("title", jira.getTitle());
        data.put("problem_summary", problemSummary);
        data.put("solution_summary", solutionSummary);
        data.put("tags", extractTags(jiraId));
        data.put("status", "resolved");
        
        milvusClient.insertVector("jira_cases", jiraId, embedding, data);
        
        // 5. 更新SimilarCase表（可选：预计算相似案例）
        updateSimilarCases(jiraId);
    }
    
    /**
     * 生成问题摘要
     */
    private String generateProblemSummary(JiraContent jira) {
        // 提取问题描述、错误信息的关键内容
        return jira.getDescription().substring(0, Math.min(200, jira.getDescription().length()));
    }
    
    /**
     * 生成解决方案摘要
     */
    private String generateSolutionSummary(TaskGraph taskGraph, GraphExecutionResult result) {
        // 概括执行的步骤和结果
        return "执行了" + taskGraph.getTasks().size() + "个步骤: " + 
               taskGraph.getTasks().stream()
                   .map(AgentTask::getName)
                   .collect(Collectors.joining(", "));
    }
    
    /**
     * 提取标签
     */
    private List<String> extractTags(String jiraId) {
        List<JiraLabels> labels = labelsRepository.findByJiraId(jiraId);
        return labels.stream().map(JiraLabels::getLabel).collect(Collectors.toList());
    }
}
```

### 12.2 相似案例推荐服务

用户提交新Jira单时，系统自动检索相似历史案例并推荐。

**SimilarCaseRecommendService：**

```java
@Service
public class SimilarCaseRecommendService {
    
    private final MilvusClient milvusClient;
    private final RagService ragService;
    private final JiraService jiraService;
    private final SimilarCaseRepository similarCaseRepository;
    
    /**
     * 查找相似案例（新Jira单场景）
     */
    public List<SimilarCaseResult> findSimilarCases(String jiraId) {
        // 1. 获取新Jira内容
        JiraContent jira = jiraService.getContent(jiraId);
        
        // 2. 生成查询向量
        String queryText = jira.getTitle() + " " + jira.getDescription();
        List<Float> queryVector = ragService.generateEmbedding(queryText);
        
        // 3. 在jira_cases集合中检索
        List<Map<String, Object>> results = milvusClient.searchSimilar(
            "jira_cases", queryVector, 5);
        
        // 4. 过滤掉当前Jira（避免自己匹配自己）
        List<SimilarCaseResult> similarCases = results.stream()
            .filter(r -> !r.get("jira_id").toString().equals(jiraId))
            .map(this::mapToSimilarCaseResult)
            .filter(r -> r.getSimilarityScore() >= 0.7)  // 相似度阈值
            .collect(Collectors.toList());
        
        return similarCases;
    }
    
    /**
     * 根据关键词查找相似案例
     */
    public List<SimilarCaseResult> findByKeywords(List<String> keywords) {
        String query = keywords.stream().collect(Collectors.joining(" "));
        List<Float> queryVector = ragService.generateEmbedding(query);
        
        List<Map<String, Object>> results = milvusClient.searchSimilar(
            "jira_cases", queryVector, 5);
        
        return results.stream()
            .map(this::mapToSimilarCaseResult)
            .collect(Collectors.toList());
    }
    
    /**
     * 映射为SimilarCaseResult
     */
    private SimilarCaseResult mapToSimilarCaseResult(Map<String, Object> result) {
        SimilarCaseResult similar = new SimilarCaseResult();
        similar.setJiraId(result.get("jira_id").toString());
        similar.setTitle(result.containsKey("title") ? result.get("title").toString() : "");
        similar.setProblemSummary(result.containsKey("problem_summary") ? 
            result.get("problem_summary").toString() : "");
        similar.setSolutionSummary(result.containsKey("solution_summary") ? 
            result.get("solution_summary").toString() : "");
        similar.setSimilarityScore(0.85f);  // 从Milvus结果中提取
        
        // 提取标签
        if (result.containsKey("tags")) {
            similar.setTags(parseTags(result.get("tags").toString()));
        }
        
        return similar;
    }
}
```

### 12.3 相似案例DTO

```java
@Data
public class SimilarCaseResult {
    
    private String jiraId;              // 相似案例的Jira号
    private String title;               // 案例标题
    private String problemSummary;      // 问题摘要
    private String solutionSummary;     // 解决方案摘要
    private float similarityScore;      // 相似度分数
    private List<String> tags;          // 标签列表
    private String problemType;         // 问题类型
    private String solutionType;        // 解决方式
    private String matchedKeywords;     // 匹配的关键字
}
```

### 12.4 相似案例推荐界面展示

在用户提交Jira单后，界面展示相似历史案例：

```
┌─────────────────────────────────────────────────────────────┐
│  相似历史案例推荐（相似度 > 70%）                              │
├─────────────────────────────────────────────────────────────┤
│  1. PROJ-100 退票订单查询失败  相似度: 85%                    │
│     问题: queryOrder返回空数据                                │
│     解决: 增加订单号校验逻辑                                   │
│     标签: [退票, 数据校验]                                    │
│     [查看详情]                                                │
│                                                              │
│  2. PROJ-89 改签流程超时  相似度: 78%                         │
│     问题: 调用外部接口超时                                    │
│     解决: 增加超时重试机制                                    │
│     标签: [改签, 超时处理]                                    │
│     [查看详情]                                                │
│                                                              │
│  [忽略推荐，继续处理当前Jira]                                  │
└─────────────────────────────────────────────────────────────┘
```

### 12.5 相似案例与流程匹配结合

当找到相似案例时，可以：
1. **直接复用方案**：如果相似度极高(>90%)，直接推荐相似案例的TaskGraph
2. **参考方案**：展示相似案例的解决步骤供参考
3. **辅助流程匹配**：相似案例的operation_name可用于流程匹配

```java
// TechSupportProcessService中的结合逻辑
public void process(ChatRequest request, SSEEmitter emitter) {
    // ...
    
    // 检索相似案例
    List<SimilarCaseResult> similarCases = similarCaseRecommendService
        .findSimilarCases(intent.getJiraId());
    
    // 如果有高相似度案例，推荐复用
    if (!similarCases.isEmpty() && similarCases.get(0).getSimilarityScore() > 0.9) {
        // 发送相似案例推荐
        sendSimilarCaseRecommendation(similarCases, emitter);
        
        // 可直接复用相似案例的流程
        OperationFlow flow = flowMatchingService.matchByOperationName(
            similarCases.get(0).getOperationName()
        );
    }
    
    // ...
}
```

---

## 相关文档

- [[task-graph-execution]] - 任务图执行详细设计
- [[knowledge-management]] - 知识库管理详细设计
- [[local-code-analysis]] - 本地代码库分析详细设计
- [[flow-matching]] - 流程匹配与任务生成详细设计

---

## 十一、提示词模板设计

### 11.1 文档解析提示词 (document-parse.st)

```
你是一个运维流程文档解析助手。请解析以下文档，提取结构化的操作流程定义。

输入文档：
{document_content}

请输出JSON格式的流程定义：
{
  "operation_name": "操作名称（如退票、改签等）",
  "keywords": ["关键字1", "关键字2"],
  "system": "所属系统",
  "steps": [
    {
      "stepNum": 步骤编号,
      "name": "步骤名称",
      "tool": "使用的工具/API名称",
      "params": [
        {
          "name": "参数名",
          "dataSource": {
            "type": "context/user_input/step_output",
            "source": "jira_attachment/current_user/step_N/manual_input"
          }
        }
      ],
      "dependsOn": [依赖的步骤编号],
      "needConfirm": true/false,
      "description": "步骤描述"
    }
  ],
  "apiList": ["涉及的API列表"]
}

注意：
1. 识别文档中描述的操作类型（如退票、改签等）
2. 提取每个步骤的工具/API调用
3. 分析步骤之间的依赖关系
4. 定义参数来源（从附件、用户输入或前序步骤输出）
5. 标记需要人工确认的步骤
```

### 11.2 流程匹配提示词 (flow-matching.st)

```
用户输入：{user_input}
Jira内容：{jira_content}

请识别用户想要执行的操作类型。

输出格式：
{
  "operation_name": "识别出的操作名称",
  "confidence": 0.95,
  "keywords_matched": ["匹配的关键字"],
  "alternative_operations": ["备选操作名称"]
}
```