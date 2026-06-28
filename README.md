# Jira 技术支持单自动化处理系统

本仓库包含两个互相配合的子项目，共同构成对话式 Jira 技术支持单自动化处理系统。

## 仓库结构

```
code-manage/
├── docs/                           # 设计文档与实现计划
├── plans/                          # 阶段实现计划索引
│
├── code-graph-app/                 # 主应用：Spring Boot 后端 (Maven)
│   ├── pom.xml
│   └── src/                        # 主应用源码
│
├── idea-code-index-exporter/       # IntelliJ IDEA 插件 + Node 工具 (Gradle)
│   ├── build.gradle.kts
│   ├── src/                        # 插件源码 (Java 21, PSI)
│   ├── tools/                      # Node 脚本 (意图字典、语义文档、RAG)
│   └── docs/                       # 插件文档与计划
│
└── README.md                       # 本文件
```

> 两个子项目是互相独立的模块，各自独立构建。外层仅保留 `docs/`、`plans/` 与这两个模块目录。

## 子项目说明

### 1. 主应用（code-graph-app/，Spring Boot）

对话式 Jira 技术支持单自动化处理系统的后端服务。

- **技术栈**：Spring Boot 2.7 + Java 11 + JPA + MySQL + Spring Security/JWT
- **AI 能力**：DashScope (OpenAI 兼容) + Qdrant 向量库 + Neo4j 知识图谱
- **构建**：`cd code-graph-app && mvn clean package`
- **运行**：`cd code-graph-app && mvn spring-boot:run`
- **详细文档**：[docs/superpowers/specs/2026-05-27-jira-tech-support-design.md](docs/superpowers/specs/2026-05-27-jira-tech-support-design.md)

### 2. IDEA 插件（idea-code-index-exporter/）

IntelliJ IDEA 插件，从 Java 项目中导出 PSI 静态事实到 JSON 文件，作为主应用知识库的数据源。

- **技术栈**：IntelliJ Platform SDK 2025.2 + Java 21 + Gradle
- **构建**：`cd idea-code-index-exporter && ./gradlew buildPlugin`
- **使用**：在 IDEA 中运行 `runIde`，然后 `Tools → Export Code Index`
- **导出产物**：`code_index.json`、`system_index.json`、`knowledge_graph.json`、`intent_seed.json`、`external_calls.json`、`config_catalog.json`
- **配套 Node 工具**：生成 `intent_dict.json`、`semantic_documents.json` 等 AI 知识文件
- **详细文档**：[idea-code-index-exporter/README.md](idea-code-index-exporter/README.md)

## 数据流

```
Java 项目 ──IDEA 插件──▶ JSON 索引文件 ──Node 工具──▶ AI 知识文件
                                                              │
                                                              ▼
                                                    主应用 (Qdrant / Neo4j / JPA)
                                                              │
                                                              ▼
                                                    对话式 Jira 技术支持
```

1. IDEA 插件从 Java 项目导出结构化索引
2. Node 工具基于索引生成意图字典、语义文档
3. 主应用读取这些文件导入向量库/图数据库
4. 用户通过对话界面发起技术支持请求，主应用进行 RAG 检索 + 知识图谱分析
