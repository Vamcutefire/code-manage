# 面向知识图谱和 Agent 自动开发的代码规范

本文档用于约束大模型在企业级代码开发、修改、重构时的编码方式。目标是让代码天然适合被静态索引、知识图谱建模、自然语言检索、影响分析、自动测试和多系统依赖维护。

大模型写代码时必须优先满足本文档。业务功能正确之外，还要保证系统事实显式、关系可追踪、契约可匹配、变更可验证。

## 1. 核心原则

### 1.1 显式优先

代码中的入口、契约、配置、数据资源、外部调用、异步关系、AOP 增强必须尽量显式表达。

推荐：

```java
@GetMapping("/realTime")
public QueryRealTimeResponse queryRealTime(QueryRealTimeRequest request) {
    return avQueryService.queryRealTime(request);
}
```

避免：

```java
@RequestMapping(path = PathBuilder.build("realTime"))
public Object handle(Map<String, Object> request) {
    return service.process(request);
}
```

### 1.2 契约优先

跨系统交互必须通过稳定契约表达，包括 HTTP API、RPC、IDL、MQ、DTO、Redis key、数据库共享表、配置项。

大模型不得随意新增无法识别的外部调用。新增外部调用时必须同时明确：

- 调用类型
- 调用目标
- 请求类型
- 响应类型
- 超时/重试/降级策略
- 配置来源
- 失败处理方式

### 1.3 类型优先

业务数据必须尽量使用明确 DTO、枚举和值对象，避免 `Map<String, Object>`、`JSONObject`、`Object` 作为核心业务边界。

推荐：

```java
public class QueryAvhResponse {
    private String flightNo;
    private Integer duration;
    private BigDecimal price;
}
```

避免：

```java
Map<String, Object> response;
JSONObject data;
Object result;
```

### 1.4 可追踪优先

字段来源、配置来源、数据写入、外部调用、异步投递都应该能从代码静态追踪。

如果某个值只能在运行时确定，大模型必须用明确命名和注释保留不确定性，不得伪装成静态确定值。

## 2. 入口规范

所有系统入口必须能被静态识别。

入口包括：

- HTTP Controller
- RPC Provider
- MQ Consumer
- 定时任务
- Listener
- CLI/Job 入口

### 2.1 HTTP 入口

推荐：

```java
@RestController
@RequestMapping("/query")
public class AvQueryController {

    @GetMapping("/realTime")
    public QueryRealTimeResponse queryRealTime(QueryRealTimeRequest request) {
        return avQueryService.queryRealTime(request);
    }
}
```

要求：

- 路径尽量使用字面量或常量。
- HTTP 方法必须明确。
- 入参和出参必须使用 DTO。
- Controller 只做参数接收、校验、调用应用服务和响应转换。

禁止：

- 在 Controller 中拼接复杂业务流程。
- 使用动态路径构造隐藏真实接口。
- 使用 `Object`、`Map` 作为主要出入参。

### 2.2 MQ Consumer 入口

推荐：

```java
@RocketMQMessageListener(topic = MqTopics.AV_CHANGE_TOPIC, consumerGroup = "avd-new")
public class AvChangeConsumer implements RocketMQListener<AvChangeEvent> {

    @Override
    public void onMessage(AvChangeEvent event) {
        avChangeService.handleChange(event);
    }
}
```

要求：

- topic 必须使用可识别常量。
- 消息体必须使用明确 DTO。
- Consumer 只负责入口转发，不承载复杂业务。

## 3. 服务分层规范

代码必须保持清晰层级，方便图谱按“接口 -> 类 -> 方法 -> 资源”展开。

推荐分层：

```text
Controller / Consumer / Job
  -> Application Service
  -> Domain Service
  -> Client / Adapter / Repository
  -> External System / Database / Redis / MQ
```

业务方法应表达明确业务步骤：

```java
public QueryResult queryRealTime(QueryRequest request) {
    validateRequest(request);
    QueryContext context = buildQueryContext(request);
    AvhResult avhResult = queryAvh(context);
    saveRequestRecord(request, avhResult);
    return buildResponse(avhResult);
}
```

避免把大量逻辑堆在一个 `handle`、`process`、`execute` 方法中。

## 4. 命名规范

命名必须服务于自然语言检索和图谱理解。

推荐动词：

```text
query
save
update
delete
build
validate
publish
consume
load
cache
convert
filter
calculate
```

推荐业务命名：

```text
queryRealTime
queryAvh
saveRequestLog
buildQueryContext
publishAvChangeEvent
loadAvhCache
```

避免模糊命名：

```text
doHandle
process
execute
run
invoke
operate
deal
handleData
```

如果必须使用框架约定方法名，例如 `execute`、`run`、`onMessage`，类名、参数名和注解必须补足业务语义。

## 5. 配置规范

配置项必须集中、类型化、可追踪。

推荐：

```java
@ConfigurationProperties(prefix = "av.avh")
public class AvhProperties {
    private boolean disabled;
    private int duration;
}
```

或：

```java
public final class ConfigKeys {
    public static final String AVH_DISABLED = "av.avh.disabled";
}
```

禁止：

```java
config.getBoolean("av.avh.disabled");
```

如果不得不使用字符串配置 key，必须保证 key 是完整字面量，不允许通过复杂拼接隐藏配置来源。

大模型新增配置时必须同时补充：

- 配置 key
- 默认值
- 配置文件位置
- 使用方法
- 影响范围
- 是否支持环境覆盖

## 6. 外部调用规范

所有外部系统调用必须通过 Client、Adapter 或 Gateway 封装。

推荐：

```java
@Component
public class QueryAvhClient {

    public QueryAvhResponse queryAvh(QueryAvhRequest request) {
        return queryAvhService.queryAvh(request);
    }
}
```

推荐增加可选元数据注解：

```java
@ExternalContract(
    type = "RPC",
    name = "QueryAvhService#queryAvh",
    request = QueryAvhRequest.class,
    response = QueryAvhResponse.class
)
public QueryAvhResponse queryAvh(QueryAvhRequest request) {
    return queryAvhService.queryAvh(request);
}
```

要求：

- 外部 HTTP URL 必须能追踪到字面量或配置 key。
- RPC/IDL 调用必须明确 interface 和 method。
- 不允许业务代码中散落裸 `RestTemplate`、`HttpClient`、`TuniuRestClient` 调用。
- 不允许在多处重复拼接同一个外部接口地址。

## 7. DTO 和字段规范

接口、RPC、MQ、数据库实体必须使用明确 DTO 或 Entity。

字段要求：

- 字段名表达业务含义。
- 字段类型明确。
- 必填字段使用注解或校验规则表达。
- 枚举值使用 enum，不使用魔法字符串。
- 字段变更必须评估上下游影响。

推荐：

```java
public class QueryRealTimeRequest {
    @NotBlank
    private String depCity;

    @NotBlank
    private String arrCity;

    private LocalDate flightDate;
}
```

禁止在跨系统契约中使用：

```java
Map<String, Object>
JSONObject
Object
String json
```

如果历史原因必须使用，必须增加字段解析方法，并在方法名中体现业务字段。

## 8. 数据库访问规范

数据库访问必须通过 Repository、DAO、Mapper 层集中表达。

推荐：

```java
public interface RealAvRequestRecordMapper {
    int saveLogs(RealAvRequestRecord record);
}
```

MyBatis XML 中 SQL 应尽量保留明确表名：

```xml
<insert id="saveLogs">
  insert into real_av_request_record (...)
</insert>
```

要求：

- 表名应能被静态识别。
- Mapper 方法名应表达读写意图。
- SQL 动作必须明确：select、insert、update、delete。
- 动态表名必须通过常量、枚举或注解说明。

避免：

```java
String sql = "insert into " + tableName + " values (...)";
```

## 9. Redis、缓存和 Key 规范

Redis key、缓存 key 必须集中定义。

推荐：

```java
public final class RedisKeys {
    public static final String AVH_CACHE = "avh:{depCity}:{arrCity}:{date}";
}
```

或：

```java
@RedisKey("avh:{depCity}:{arrCity}:{date}")
public String buildAvhCacheKey(String depCity, String arrCity, LocalDate date) {
    return String.format("avh:%s:%s:%s", depCity, arrCity, date);
}
```

要求：

- key 前缀必须稳定。
- 动态部分必须能从方法参数或字段追踪。
- TTL 配置必须能追踪到配置项或常量。
- 缓存读写方法必须命名清楚。

## 10. MQ 和事件规范

MQ topic、tag、consumer group、message type 必须显式。

推荐：

```java
public final class MqTopics {
    public static final String AV_CHANGE_TOPIC = "av.change.topic";
}
```

消息体必须是 DTO：

```java
public class AvChangeEvent {
    private String flightNo;
    private String depCity;
    private String arrCity;
}
```

发布消息时必须通过 Publisher 封装：

```java
public class AvChangePublisher {
    public void publishChange(AvChangeEvent event) {
        mqTemplate.send(MqTopics.AV_CHANGE_TOPIC, event);
    }
}
```

## 11. 异步和线程池规范

异步关系必须可识别，不能让调用链断裂。

推荐：

```java
@Async("recordExecutor")
public void saveLogAsync(RealAvRequestRecord record) {
    recordDao.saveLogs(record);
}
```

或：

```java
recordQueueHandler.offer(record);
```

Handler 必须显式泛型和执行方法：

```java
public class RealAvRequestRecordQueueHandler
        extends AbstractAsyncQueuedHandler<RealAvRequestRecord> {

    @Override
    protected void execute(RealAvRequestRecord record) {
        realAvRequestRecordDao.saveLogs(record);
    }
}
```

要求：

- 线程池 bean 名称必须明确。
- 线程池配置必须能追踪到配置项。
- 异步入口和异步执行目标必须可静态关联。
- 需要说明异步是否影响主接口响应。

## 12. AOP 和事务规范

AOP、事务、熔断、限流、监控注解必须保留语义。

推荐：

```java
@Transactional
@HystrixCommand(commandKey = "queryAvh")
@TspMethod(name = "实时查询可用舱")
public QueryResult queryAvh(QueryRequest request) {
    ...
}
```

要求：

- 事务边界必须在业务方法或应用服务方法上清晰表达。
- 熔断、限流、重试必须说明目标外部调用。
- AOP pointcut 不应过度依赖模糊表达式。

## 13. 错误处理和降级规范

外部调用、数据库、Redis、MQ、异步任务必须有明确错误处理。

要求：

- 捕获异常时不得吞异常。
- 日志必须包含关键业务标识。
- 降级逻辑必须显式命名。
- 重试策略必须可追踪。
- 返回默认值时必须说明原因。

推荐：

```java
try {
    return queryAvhClient.queryAvh(request);
} catch (TimeoutException ex) {
    log.warn("query avh timeout, requestId={}", request.getRequestId(), ex);
    return fallbackQueryAvh(request);
}
```

## 14. 测试规范

大模型修改代码时必须优先补充或更新测试。

至少覆盖：

- 入口参数校验
- 核心业务分支
- 外部调用封装
- 配置开关
- 数据库 Mapper
- Redis key 构造
- MQ 发布/消费
- 异步执行路径
- 契约兼容性

如果无法运行测试，必须在交付说明中明确说明原因和风险。

## 15. 可选图谱注解规范

为了提升知识图谱准确率，可以逐步引入轻量注解。注解不应替代清晰代码，只作为静态分析增强。

示例：

```java
@GraphNode(
    type = "BusinessStep",
    name = "实时查询可用舱",
    domain = "available-flight"
)
public QueryResult queryRealTime(QueryRequest request) {
    ...
}
```

```java
@DataResource(type = "mysql", name = "real_av_request_record", operation = "insert")
public int saveLogs(RealAvRequestRecord record) {
    ...
}
```

```java
@ExternalContract(
    type = "RPC",
    name = "QueryAvhService#queryAvh",
    request = QueryAvhRequest.class,
    response = QueryAvhResponse.class
)
```

```java
@RedisKey("avh:{depCity}:{arrCity}:{date}")
```

## 16. 大模型写代码前检查清单

大模型在修改代码前必须回答：

- 本次修改目标是什么？
- 涉及哪些入口接口、MQ、Job 或 Listener？
- 涉及哪些类和方法？
- 是否影响外部契约？
- 是否影响 DTO 字段？
- 是否影响数据库表、Redis key、MQ topic？
- 是否新增或修改配置项？
- 是否涉及异步、AOP、事务、线程池？
- 是否需要更新测试？
- 是否存在静态分析无法确认的运行时值？

## 17. 大模型写代码时约束

大模型必须：

- 使用明确类型，不随意引入 `Map<String, Object>`。
- 使用明确方法名，不新增模糊 `process`、`handle` 逻辑。
- 新增外部调用时封装为 Client/Adapter。
- 新增配置时集中定义并补默认值。
- 新增数据访问时通过 Mapper/Repository。
- 新增 Redis/MQ 时集中定义 key/topic。
- 新增异步时保证入口和执行目标可关联。
- 保留源码中已有架构风格，不做无关重构。

大模型不得：

- 用动态字符串隐藏接口、SQL、Redis key、MQ topic。
- 在业务代码中散落外部 HTTP/RPC 调用。
- 使用裸字符串配置 key 到处读取。
- 吞异常或返回无解释默认值。
- 在没有影响分析的情况下修改接口出入参。
- 在没有测试或说明的情况下交付高风险修改。

## 18. 大模型交付说明规范

每次修改完成后，大模型必须输出：

```text
变更目标：
影响入口：
影响类/方法：
影响配置：
影响数据库/Redis/MQ：
影响外部接口：
影响 DTO/契约：
异步/AOP/事务影响：
测试验证：
未知风险：
```

如果某项没有影响，必须明确写“未发现”。如果无法静态确认，必须写“未知，需要人工确认”，不能省略。

## 19. 总结

面向知识图谱和 Agent 自动开发的代码，必须满足：

```text
入口显式
契约显式
配置显式
数据资源显式
外部调用显式
异步关系显式
DTO 字段显式
业务步骤显式
风险和未知项显式
```

这套规范的目标不是让代码变复杂，而是让代码更容易被机器理解、更容易被大模型安全修改、更容易做跨系统影响分析。
