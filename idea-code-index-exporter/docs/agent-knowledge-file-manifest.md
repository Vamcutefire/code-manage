# Agent 知识文件清单与维护规范

本文档定义单系统到多系统演进时需要维护的知识文件、每个文件的作用、生成方式和使用方式。目标是让大模型在开发代码前能准确理解系统，在修改代码后能持续维护知识图谱。

## 1. 文件总览

建议每个系统维护以下文件：

```text
code_index.json
system_index.json
knowledge_graph.json

.ai-knowledge/
  system_profile.json
  business_glossary.json
  semantic_documents.json
  semantic_overrides.json
  human_corrections.json
  recall_eval_queries.json
  requirement_cases/
  impact_reports/
  rag_contexts/
```

## 2. 基础索引文件

### code_index.json

作用：

- 记录代码结构。
- 包含文件、类、方法、参数、源码片段、方法调用关系。
- 是定位具体代码和补充源码证据的基础。

来源：

- IDEA 插件自动生成。

维护方式：

- 代码变更后重新生成。
- 不建议人工修改。

### system_index.json

作用：

- 记录系统级事实。
- 包含接口、配置、库表、Mapper SQL、Redis、MQ、外部接口、依赖、异步/AOP 等。

来源：

- IDEA 插件自动生成。

维护方式：

- 代码或配置变更后重新生成。
- 不建议人工修改。

### knowledge_graph.json

作用：

- 记录图谱节点和边。
- 用于调用链、影响分析、上下游扩展、数据资源关联。

来源：

- 由 `code_index.json` 和 `system_index.json` 自动生成。

维护方式：

- 基础索引更新后重新生成。
- 不建议人工修改。

## 3. AI 知识增强文件

### .ai-knowledge/system_profile.json

作用：

- 记录系统身份和业务范围。
- 帮助大模型知道当前系统是谁、属于哪个业务域、索引文件在哪里。

建议内容：

```json
{
  "systemId": "avd_new",
  "systemName": "avd_new",
  "domains": ["可用舱", "实时查询", "AVH"],
  "repoPath": "/path/to/project",
  "owners": [],
  "indexFiles": {
    "codeIndex": "code_index.json",
    "systemIndex": "system_index.json",
    "knowledgeGraph": "knowledge_graph.json"
  }
}
```

维护方式：

- 人工初始化。
- 系统名称、业务域、仓库路径变化时更新。

### .ai-knowledge/business_glossary.json

作用：

- 记录业务词、缩写、别名、含义和证据。
- 解决旧系统缺注释、命名缩写多、自然语言难召回的问题。

示例：

```json
{
  "terms": [
    {
      "term": "avh",
      "meaning": "可用舱查询",
      "aliases": ["可用舱", "AVH"],
      "evidence": ["/query/realTime", "QueryAvhService.Iface#queryAvh"],
      "confidence": 0.9
    }
  ]
}
```

维护方式：

- 自动抽取初稿。
- 每次需求开发后把确认过的业务含义补进去。
- 人工确认优先级高于模型推断。

### .ai-knowledge/semantic_documents.json

作用：

- 自然语言召回入口。
- 把接口、方法、配置、表、Redis、MQ、外部接口等图谱节点转成可搜索文档。

来源：

- 由基础索引、知识图谱、业务词典、人工修正共同生成。

维护方式：

- 基础索引、业务词典或人工修正变化后重新生成。
- 不建议直接人工编辑。

### .ai-knowledge/semantic_overrides.json

作用：

- 记录人工确认的关系补充或修正。
- 用于弥补静态分析无法识别或识别错误的图谱关系。

示例：

```json
{
  "overrides": [
    {
      "targetNode": "endpoint:GET /query/realTime",
      "addRelations": [
        {
          "type": "READS_CONFIG",
          "target": "config:av.avh.disabled",
          "reason": "人工确认实时查询链路依赖该配置"
        }
      ]
    }
  ]
}
```

维护方式：

- 每次发现漏链、错链后写入。
- 重新生成 `semantic_documents.json` 时自动合并。

### .ai-knowledge/human_corrections.json

作用：

- 记录人工对大模型分析结果的纠正。
- 用于持续修正业务词典、语义文档和图谱覆盖。

建议记录：

- 错误召回
- 漏召回
- 错误业务解释
- 人工确认的真实链路
- 静态无法确认的运行时事实

### .ai-knowledge/recall_eval_queries.json

作用：

- 召回评测集。
- 用真实需求验证自然语言是否能命中正确节点。

示例：

```json
[
  {
    "query": "/query/realTime 响应时长太长",
    "expectedNodes": [
      "endpoint:GET /query/realTime",
      "external:QueryAvhService.Iface#queryAvh",
      "table:real_av_request_record"
    ]
  }
]
```

维护方式：

- 每做一个典型需求，补一条测试问题。
- 每次生成新的 `semantic_documents.json` 后跑评测。

### .ai-knowledge/requirement_cases/

作用：

- 保存每次自然语言需求的结构化结果。
- 让系统逐步沉淀“需求 -> 目标节点 -> 影响范围 -> 处理结果”。

建议文件名：

```text
REQ-20260604-001-real-time-latency.json
```

建议内容：

- 原始需求
- 意图
- 目标节点
- 命中的接口/类/方法
- 确认过的配置、表、Redis、MQ、外部接口
- 未知项
- 最终处理结论

### .ai-knowledge/impact_reports/

作用：

- 保存每次开发前的影响分析。
- 用于判断改动会影响哪些接口、类、方法、配置、数据资源、外部系统。

建议内容：

- 变更目标
- 影响入口
- 影响方法
- 影响配置
- 影响数据库/Redis/MQ
- 影响外部接口
- 风险等级
- 需要人工确认的未知项

### .ai-knowledge/rag_contexts/

作用：

- 保存某次问题生成的大模型上下文。
- 用于审计和复盘，不建议作为长期知识源。

维护方式：

- 每次需求临时生成。
- 可以按需保留最近或重要需求。

## 4. 每次需求开发流程

每次自然语言需求都必须走以下流程：

```text
1. 读取 system_profile
2. 使用 semantic_documents 召回候选节点
3. 使用 knowledge_graph 扩展上下游链路
4. 回到 code_index / system_index 补充证据
5. 生成 rag_context
6. 生成 impact_report
7. 大模型按编码规范修改代码
8. 编译、测试、验证
9. 记录 requirement_case
10. 写入 human_corrections / semantic_overrides / business_glossary
11. 重新生成 semantic_documents
```

## 5. 代码变更后的更新流程

代码每次变更后，应按以下顺序刷新：

```text
1. 重新运行 IDEA 插件
2. 更新 code_index.json
3. 更新 system_index.json
4. 更新 knowledge_graph.json
5. 合并 business_glossary / semantic_overrides
6. 重新生成 semantic_documents.json
7. 运行 recall_eval_queries 评测
8. 如果召回变差，检查生成规则或人工修正
```

## 6. 与编码规范的关系

本文件定义“知识文件如何维护”。

`graph-friendly-agent-coding-standard.md` 定义“大模型如何写代码”。

两者配合后，大模型开发代码时必须做到：

- 新增入口能被 `system_index.json` 识别。
- 新增方法能被 `code_index.json` 识别。
- 新增调用关系能进入 `knowledge_graph.json`。
- 新增配置、表、Redis、MQ、外部接口能进入系统事实。
- 新增业务含义能沉淀到 `business_glossary.json`。
- 新增或修正的图谱关系能沉淀到 `semantic_overrides.json`。
- 典型需求能沉淀到 `requirement_cases/` 和 `recall_eval_queries.json`。

## 7. 能否保证所有代码都符合图谱准则

这套文件和规范可以显著提高一致性，但不能单靠文档保证所有代码自动符合。

要达到企业级稳定效果，还需要三类约束：

```text
1. 开发前约束
   大模型必须读取编码规范和当前 rag_context。

2. 开发中约束
   大模型必须使用显式入口、显式契约、显式配置、显式数据资源。

3. 开发后验证
   重新生成三大索引，检查新增代码是否进入图谱。
```

如果某次修改后：

- 新接口没有出现在 `system_index.json`
- 新方法没有出现在 `code_index.json`
- 新外部调用没有出现在 `knowledge_graph.json`
- 新配置没有出现在系统事实里
- 新数据资源没有进入语义文档

则说明代码不符合图谱友好准则，需要补代码结构、注解、常量、封装或人工 override。

## 8. 最小可执行闭环

当前阶段建议先实现这个最小闭环：

```text
基础索引三文件
  + business_glossary
  + semantic_documents
  + semantic_overrides
  + requirement_cases
  + impact_reports
  + recall_eval_queries
```

这套闭环跑通后，`avd_new` 每做一次需求，系统知识都会变得更完整，后续自然语言开发的命中率和可信度也会逐步提高。
