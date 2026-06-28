---
name: analysis-decision-state
description: 对话式路径收敛分析设计，先系统级识别，再通过用户确认和知识图谱逐步裁剪代码路径，最终每次只给 LLM 单一路径上下文。
metadata:
  type: feature-design
  date: 2026-06-23
---

# 对话式路径收敛分析设计

## 背景

当前分析流程已经具备系统知识库、意图词典、Neo4j 知识图谱、Qdrant 语义检索和 code_index 源码索引。但深度分析仍然偏“一次性展开”：入口识别后直接展开调用链，再把一批调用树、关系和代码片段交给 LLM。

这个方式有三个问题：

1. 用户已知的入参、配置、日志现象没有在分析前充分利用。
2. 代码分支没有被显式建模，容易让 LLM 在多条路径中猜。
3. 上下文过大时，LLM 可能忽略关键路径或关键方法。

新的目标是把系统改成“对话式路径收敛器”：先识别系统，再识别入口和分支条件，然后批量收集会影响路径和结论的未知数据，一次性给用户确认。用户能提供多少就吸收多少，无法提供的数据被记录为缺失事实。能够确定路径时只分析该路径，不能确定时记录多条候选路径并一次只选择一条给 LLM。

## 核心原则

1. Qdrant/语义匹配只用于初始定位，不用于已确定链路上的源码获取。
2. 知识图谱负责确定调用链和上下游关系。
3. code_index 或源码文件负责按 methodLabel 精确获取源码片段。
4. 遇到分支条件、配置项、入参字段、Redis/DB/外部接口数据等未知信息时，先进入批量未知数据收集，而不是边分析边零散追问。
5. 如果用户无法提供数据，系统记录多路径选项，不把所有路径一次性塞给 LLM。
6. LLM 每次只分析一个“已裁剪路径包”，并明确该路径的假设条件和缺失数据。

## 目标流程

```text
用户问题 + 可选入参/日志/配置
  -> 系统级识别
  -> 入口候选识别
  -> 用户选择入口或系统自动选最高置信入口
  -> 图谱展开近端调用链
  -> 识别分支条件和未知数据
  -> 批量向用户展示需要确认的数据
  -> 用户补充能提供的数据，系统记录其余缺失数据
  -> 生成一条或多条候选路径
  -> 每次选择一条路径构建 LLM 上下文
  -> LLM 输出该路径分析
  -> 用户可切换路径或补充数据继续收敛
```

## 模块设计

### Analysis Session

分析会话不是简单聊天记录，而是结构化决策状态。每个会话记录：

- `conversationId`: 对话 ID。
- `question`: 原始问题。
- `systemCandidates`: 系统候选，例如 `ats-avd`。
- `selectedSystem`: 当前确认的系统。
- `entryPointCandidates`: 入口候选。
- `selectedEntryPoint`: 当前入口。
- `knownFacts`: 已知事实，例如 `options contains combineWithFlt`。
- `unknownFacts`: 待确认事实，例如 `request.systemId`、配置值、Redis key。
- `branchPoints`: 代码分支点。
- `pathCandidates`: 候选路径。
- `activePathId`: 当前分析路径。
- `llmContextIncluded`: 对话历史是否进入 LLM，目前保持 false。

### Branch Point

分支点来自代码中的条件判断、switch、配置读取、枚举选项判断和外部数据判断。

以 `AvApi#query` 为例：

```java
if (request.isOn(AvOption.combineWithFlt)) {
    result = combineWithFltService.av(request);
} else {
    result = avFacadeService.av(request);
}
```

应建模为：

- 条件：`request.isOn(AvOption.combineWithFlt)`
- 需要用户确认的数据：请求 options 是否包含 `combineWithFlt`
- true 路径：`AvApi#query -> CombineWithFltService#av -> AvFacadeService#av`
- false 路径：`AvApi#query -> AvFacadeService#av`
- 状态：unknown / true / false / user_unavailable

### Unknown Fact Batch

系统在进入路径候选生成前，先汇总当前入口近端调用链里会影响分析的未知数据，形成一个批量确认清单。清单不只包含分支条件，也包含后续结论可能依赖的数据来源。

每个未知数据项记录：

- `factKey`: 结构化键，例如 `request.options.combineWithFlt`。
- `label`: 用户可读名称，例如 `请求 options 是否包含 combineWithFlt`。
- `source`: 来源类型，例如 request / config / redis / database / external-api。
- `reason`: 为什么需要它，例如 `决定 AvApi#query 走组合航班路径还是普通 AV 路径`。
- `example`: 用户可以提供的数据格式。
- `status`: unknown / provided / unavailable。
- `value`: 用户提供后的值。

示例批量清单：

```text
我需要先确认这些数据，能提供多少填多少：
1. request.options 是否包含 combineWithFlt
   影响：决定是否进入 CombineWithFltService.av
   示例：combineWithFlt=true/false

2. request.systemId
   影响：影响实时查询权限、变价开关、配置判断
   示例：systemId=123

3. request.sysCode
   影响：影响实时查询权限和系统来源判断
   示例：sysCode=APP

4. 当前查询是否只读缓存/readCacheOnly
   影响：决定缓存无数据时是否会走实时查询
   示例：readCacheOnly=true/false
```

用户没有提供的数据不会阻塞分析，会被记录为 unavailable 或 unknown，并进入路径假设和缺失数据清单。

### Path Candidate

每条路径是一个可单独分析的上下文单元：

- `pathId`
- `assumptions`: 路径假设，例如 `combineWithFlt=true`
- `methods`: 按顺序排列的 methodLabel 列表
- `branchDecisions`: 该路径对应的分支选择
- `missingFacts`: 仍然缺失的数据
- `sourceSnippets`: 按 methodLabel 精确获取的源码片段
- `relations`: 表、配置、Redis、外部 API
- `confidence`: 路径置信度
- `status`: pending / active / analyzed / excluded

LLM 输入只使用一个 `PathCandidate`，而不是全部候选路径。

## 用户交互设计

### 首轮

用户输入问题后，系统先返回系统和入口候选。如果问题能明确落到单系统，直接进入入口选择；如果不明确，则先问系统。

示例：

```text
我判断这个问题最可能属于 ats-avd，原因是命中了“余位查询/AV/query”相关入口。
是否按 ats-avd 继续分析？
```

### 分支确认

遇到无法判断的关键分支时，系统优先把它放进 Unknown Fact Batch，和其他入参、配置、Redis、DB、外部接口数据一起给用户确认。只有当用户补充后仍发现某个分支无法裁剪，才进行二次追问。

示例：

```text
我先发现这些会影响路径的数据：
1. request.isOn(AvOption.combineWithFlt)
2. request.systemId
3. request.sysCode

其中 AvApi#query 中有一个关键分支：
request.isOn(AvOption.combineWithFlt)

请确认这次请求 options 是否包含 combineWithFlt。
如果没有请求参数，我可以先按两条路径分别记录，并优先分析更常见的 AvFacadeService.av 路径。
```

### 用户无法提供数据

如果用户没有入参、配置、Redis 或 DB 数据，系统不阻塞整个分析，而是把每个无法提供的数据记录为缺失事实，再记录路径假设：

```text
已记录未知条件：combineWithFlt 未确认。
我将保留两条路径：
A. combineWithFlt=true
B. combineWithFlt=false

先分析路径 B：AvApi#query -> AvFacadeService#av。
```

## LLM 上下文策略

LLM 上下文只包含：

1. 用户原始问题。
2. 当前路径假设。
3. 当前路径上的方法源码片段。
4. 当前路径相关的表、配置、Redis、外部 API。
5. 当前路径仍缺失的数据清单。

不包含：

1. 全量聊天历史。
2. 其他候选路径的源码。
3. 与当前路径无关的系统、接口、DTO getter/setter。
4. Qdrant 语义命中的噪声片段。

## 数据来源优先级

1. 系统识别：系统注册表、意图词典、入口元数据、语义检索。
2. 入口定位：意图词典、Endpoint 图谱、语义检索。
3. 调用链：Neo4j `CALLS` 边。
4. 源码片段：按 methodLabel 从 code_index 或源码文件精确读取。
5. 分支条件：源码 AST / code_index call facts / 条件表达式解析。
6. 业务数据：用户提供的入参、日志、配置、Redis、DB、外部接口结果。

## API 设计

保留现有接口，并新增状态推进语义。

- `POST /api/analyze/entry-points`
  - 输入：问题、可选 conversationId、可选入参文本。
  - 输出：系统候选、入口候选、conversationId。

- `POST /api/analyze/resolve-next`
  - 输入：conversationId、用户补充数据或选择。
  - 输出：下一步动作，可能是继续追问、路径候选、或可分析路径。

- `POST /api/analyze/deep-stream`
  - 输入：conversationId、pathId。
  - 输出：当前路径的流式分析。

现有前端可以先复用消息气泡展示这些状态，不需要立刻重做 UI。

## 实施阶段

### 第一阶段：结构化状态

- 扩展 AnalysisConversationService，新增 AnalysisSession 状态。
- 记录系统、入口、已知/未知事实、路径候选。
- 对话内容继续保存，但不进入 LLM。

### 第二阶段：精确源码获取

- 调用链从 Neo4j 获取。
- 源码按 methodLabel 从 code_index 精确读取。
- 移除已确定路径上的 Qdrant 代码片段匹配依赖。

### 第三阶段：分支识别和批量确认

- 识别常见分支：
  - `request.isOn(AvOption.xxx)`
  - `if (config.xxx)`
  - `if (CollectionUtils.isEmpty(...))`
  - `if (result == null)`
- 把分支条件转成用户可理解的问题。
- 汇总分支条件、入参字段、配置项、Redis/DB/外部接口依赖，形成 Unknown Fact Batch。
- 用户一次性补充可提供的数据；未提供的数据进入缺失事实清单。

### 第四阶段：路径候选和单路径 LLM

- 为每条路径生成 PathCandidate。
- deep-stream 每次只分析一个 pathId。
- 用户可切换路径继续分析。

## 验收标准

1. 对“余位查询接口无数据返回”能先识别 `ats-avd` 和 `AvApi#query`。
2. 能识别 `request.isOn(AvOption.combineWithFlt)` 是分支条件。
3. 在进入路径分析前，系统能一次性列出 `combineWithFlt`、`systemId`、`sysCode`、缓存/实时查询相关开关等未知数据项。
4. 用户提供 `combineWithFlt=true` 时，只分析 `AvApi#query -> CombineWithFltService#av -> AvFacadeService#av` 相关路径。
5. 用户提供 `combineWithFlt=false` 时，只分析 `AvApi#query -> AvFacadeService#av` 相关路径。
6. 用户不提供入参时，系统记录两条路径候选，并默认只给 LLM 一条路径。
7. `AvFacadeService#av` 和 `AvQueryService#avFromCache` 的源码片段必须通过 methodLabel 精确获取。
8. LLM 输入中不包含无关系统、无关路径和全量聊天历史。

## 风险和约束

- 初期分支识别不需要覆盖所有 Java 表达式，先覆盖当前业务常见模式。
- 如果 code_index 缺少 sourceSnippet，需要 fallback 到源码文件路径和行号读取方法体。
- 如果图谱缺边，应明确提示“图谱缺失该调用关系”，不能让 LLM 猜。
- 用户提供的入参可能是日志、JSON、自然语言，需要先做宽松解析，再把不确定字段交给用户确认。
