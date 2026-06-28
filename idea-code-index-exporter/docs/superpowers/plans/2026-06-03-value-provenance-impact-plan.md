# Value Provenance Impact Analysis Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a method/code-fragment impact view that shows interface -> class -> method execution flow, with each level showing configs, data sources, inputs, external calls, dependencies, and unresolved values with evidence.

**Architecture:** Extend the IDEA plugin exporter to collect value provenance facts from PSI, then let the local viewer analyze those facts together with method call edges. Keep raw index data in JSON and keep UI flow rendering in `tools/system-index-viewer.html`.

**Tech Stack:** IntelliJ Platform PSI Java APIs, Java 21, Gradle, JSON files, browser-only JavaScript viewer, Node.js test script.

---

### Task 1: Define Value Provenance Schema

**Files:**
- Modify: `src/main/java/com/codex/codeindex/SystemIndexExporter.java`
- Modify: `tools/system-index-analyzer.js`
- Modify: `tools/test-system-index-analyzer.js`

- [ ] **Step 1: Add schema shape to analyzer test**

Add a test expectation for method-level `valueRefs`:

```js
assert.ok(methodNode.valueRefs.some(ref =>
  ref.type === 'config'
  && ref.name === 'av.byAvh.duration'
  && ref.value === 'true'
  && ref.source === '@Value'
));
assert.ok(methodNode.valueRefs.some(ref =>
  ref.type === 'input'
  && ref.name === 'request.orgAirport'
  && ref.source === 'method-parameter'
));
assert.ok(methodNode.valueRefs.some(ref =>
  ref.valueKnown === false
  && ref.reason
));
```

- [ ] **Step 2: Run test and verify it fails**

Run:

```bash
node tools/test-system-index-analyzer.js
```

Expected: FAIL because `valueRefs` is not yet produced.

- [ ] **Step 3: Define standard value ref fields**

Use this structure everywhere:

```json
{
  "type": "config | input | data-source | external-api | dependency | field | constant | unknown",
  "name": "logical name",
  "value": "known concrete value or null",
  "valueKnown": true,
  "source": "@Value | method-parameter | mapper-xml | http-client | redis-key | unresolved",
  "evidence": "file:line or method call",
  "ownerMethod": "class#method(...)",
  "confidence": 0.9,
  "reason": "why this was classified this way"
}
```

### Task 2: Export Java Config Provenance

**Files:**
- Modify: `src/main/java/com/codex/codeindex/SystemIndexExporter.java`

- [ ] **Step 1: Export `@Value` fields generically**

For every Java field annotation matching `${key:default}`:

```java
@Value("${av.byAvh.duration:true}")
private boolean avByAvhDuration;
```

Export:

```json
{
  "type": "config",
  "name": "av.byAvh.duration",
  "value": "true",
  "valueKnown": true,
  "source": "@Value",
  "ownerClass": "com.tuniu.avd.utils.SystemConfig",
  "ownerField": "avByAvhDuration",
  "accessorMethods": [
    "com.tuniu.avd.utils.SystemConfig#isAvByAvhDuration()",
    "com.tuniu.avd.utils.SystemConfig#getAvByAvhDuration()"
  ]
}
```

- [ ] **Step 2: Verify with `av.byAvh.duration`**

After re-export, run:

```bash
node -e 'const d=require("/Users/wenmin/Documents/ideaProj/avd_new/system_index.json"); console.log(d.configKeys.filter(x=>x.key==="av.byAvh.duration"))'
```

Expected: one row with `source: "java-value-annotation"` or equivalent.

### Task 3: Export Method Value References

**Files:**
- Modify: `src/main/java/com/codex/codeindex/JavaCodeIndexExporter.java`
- Modify: `src/main/java/com/codex/codeindex/SystemIndexExporter.java`

- [ ] **Step 1: Add method parameter metadata**

For every method export:

```json
{
  "parameters": [
    {
      "name": "request",
      "type": "com.tuniu.avd.intf.dto.av.RealAvRequest",
      "annotations": []
    }
  ]
}
```

- [ ] **Step 2: Export getter calls on method parameters as input refs**

For code like:

```java
request.getOrgAirport()
```

Export:

```json
{
  "type": "input",
  "name": "request.orgAirport",
  "value": null,
  "valueKnown": false,
  "source": "method-parameter",
  "evidence": "request.getOrgAirport()",
  "confidence": 0.85,
  "reason": "value comes from request parameter DTO"
}
```

- [ ] **Step 3: Export field access and constants**

Recognize:

```java
this.xxx
SomeClass.CONSTANT
```

Classify as `field` or `constant`; if value is not statically resolved, mark `valueKnown=false`.

### Task 4: Export Data Source Provenance

**Files:**
- Modify: `src/main/java/com/codex/codeindex/SystemIndexExporter.java`

- [ ] **Step 1: MySQL table refs**

For MyBatis XML statements, produce value refs:

```json
{
  "type": "data-source",
  "name": "route_corresponding_ibe_page_record",
  "value": "route_corresponding_ibe_page_record",
  "valueKnown": true,
  "source": "mybatis-xml",
  "evidence": "RouteCorrespondIbePageRecord.xml:select queryPageCount",
  "confidence": 0.9
}
```

- [ ] **Step 2: Redis key refs**

Detect common Redis calls and key arguments:

```java
redisTemplate.opsForValue().get(key)
cacheService.get("RealTimeOut:" + realTimeTimeOutLimit)
```

Export known literal prefixes and mark unresolved parts:

```json
{
  "type": "data-source",
  "subtype": "redis",
  "name": "RealTimeOut:*",
  "value": null,
  "valueKnown": false,
  "source": "redis-key-expression",
  "reason": "key suffix is computed from runtime variable"
}
```

- [ ] **Step 3: Other data sources**

Add pattern buckets for:

```text
MQ topic/tag
Elasticsearch index
Mongo collection
Local file path
```

Unknown but suspicious values must be `type: "unknown"` with `reason`.

### Task 4A: Export MQ, Async, Thread Pool, Cache, Transaction, RPC Facts

**Files:**
- Modify: `src/main/java/com/codex/codeindex/SystemIndexExporter.java`
- Modify: `src/main/java/com/codex/codeindex/JavaCodeIndexExporter.java`
- Modify: `tools/system-index-analyzer.js`
- Modify: `tools/test-system-index-analyzer.js`

- [ ] **Step 1: MQ producer and consumer facts**

Recognize:

```text
kafkaTemplate.send
rabbitTemplate.convertAndSend
rocketMQTemplate.syncSend / asyncSend
streamBridge.send
@KafkaListener
@RabbitListener
@RocketMQMessageListener
@StreamListener
```

Export topic, tag, consumer group, direction, source, evidence, confidence, and unknown reason.

- [ ] **Step 2: Async and thread-pool facts**

Recognize:

```text
executor.submit / execute
CompletableFuture.supplyAsync / runAsync
new Thread(...).start
@Async
@Scheduled
ThreadPoolTaskExecutor bean definitions
```

Thread-pool configuration must be displayed on the specific method/code block that submits async work.

- [ ] **Step 3: Cache facts**

Recognize Redis/cache operations:

```text
redisTemplate.opsForValue().get/set/delete
StringRedisTemplate
cacheService.get/set/del
@Cacheable / @CachePut / @CacheEvict
```

Export operation type, key expression, known literal prefix, TTL when visible, and unresolved runtime parts.

- [ ] **Step 4: Transaction, RPC, fallback, permission facts**

Recognize:

```text
@Transactional
Dubbo / Feign / gRPC / Thrift clients
Hystrix / Sentinel fallback
permission/auth annotations
switch/enable/gray/whiteList config keys
```

Classify as `transaction`, `rpc`, `fallback`, `control-switch`, or `auth`.

### Task 5: Build Interface-First Flow Analysis

**Files:**
- Modify: `tools/system-index-analyzer.js`
- Modify: `tools/test-system-index-analyzer.js`

- [ ] **Step 1: Endpoint query must start from handler only**

When query matches endpoint path `/query/realTime`, seed only:

```text
Endpoint.handler
```

Do not include test methods or unrelated string matches.

- [ ] **Step 2: Build ordered flow**

Build:

```text
Interface
  Class
    Method
      downstream Method
```

Use PSI call order as method order. Stop project expansion at:

```text
external jar method
unresolved call
max depth
```

- [ ] **Step 3: Aggregate value refs upward**

Method refs aggregate to class, class refs aggregate to interface, interface refs aggregate to project.

Each level must show:

```text
configs
inputs
data sources
external APIs
dependencies
unknowns
```

### Task 6: Redesign Viewer For Flow

**Files:**
- Modify: `tools/system-index-viewer.html`

- [ ] **Step 1: Replace flat cards with vertical flow**

Render:

```text
Project: avd_new
  Interface: GET /query/realTime
    Class: AvApi
      Method: queryRealTime(...)
    Class: AvFacadeService
      Method: avRealTime(...)
```

- [ ] **Step 2: At every level, show summary first**

Each node displays:

```text
配置项名称及具体值
入参字段
数据源/库表/Key
外部接口
依赖/JAR
未知/项目内未发现
```

- [ ] **Step 3: Show unknowns explicitly**

Examples:

```text
URL comes from method parameter; concrete value not resolved in project.
Redis key suffix is runtime variable.
External jar method reached; stopped at org.apache.http.client.HttpClient#execute.
```

### Task 7: Regression Verification With `/query/realTime`

**Files:**
- No code files changed in this task.

- [ ] **Step 1: Compile plugin**

Run:

```bash
JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ./gradlew compileJava
```

Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 2: Re-run plugin export**

Run `runIde`, open `avd_new`, then:

```text
Tools -> Export Code Index
```

Expected updated:

```text
/Users/wenmin/Documents/ideaProj/avd_new/code_index.json
/Users/wenmin/Documents/ideaProj/avd_new/system_index.json
```

- [ ] **Step 3: Verify `/query/realTime`**

Open:

```text
tools/system-index-viewer.html
```

Select both JSON files and search:

```text
/query/realTime
```

Expected:

```text
Interface: GET /query/realTime
  Class: AvApi
    Method: queryRealTime(...)
  ...
Config includes av.byAvh.duration = true
TuniuRestClient#init() is not listed as external API
Unknown URL values are marked as unresolved parameter/config-derived values
```
