# Phase 7: 任务图编排模块 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现任务图编排执行引擎，支持大模型生成任务图、分层并发执行、人工确认节点。

**Architecture:** 使用DAG（有向无环图）表示任务依赖关系，同层任务并发执行，跨层任务串行执行。

**Tech Stack:** CompletableFuture, ExecutorService

---

## 文件结构

```
src/main/java/org/example/smartcustomer/
├── dto/
│   ├── TaskGraph.java                # 任务图DTO
│   ├── AgentTask.java                # 单个任务DTO
│   ├── TaskResult.java               # 任务结果DTO
│   ├── GraphExecutionResult.java     # 图执行结果DTO
│   └── ExecutionConfirmRequest.java  # 执行确认请求DTO
├── service/
│   ├── TaskGraphExecutor.java        # 任务图执行引擎
│   ├── TaskPlannerService.java       # 任务规划服务
│   └── ExecutionService.java         # 执行管理服务
├── tools/
│   └── ToolScanner.java              # 工具扫描注册器
│   └── ToolRegistry.java             # 工具注册表
├── controller/
│   └── ExecutionController.java      # 执行控制器
└── exception/
    └── ToolExecutionException.java   # 工具执行异常
    └── TaskGraphException.java       # 任务图异常
```

---

## Task 1: 创建任务图相关DTO

**Files:**
- Create: `src/main/java/org/example/smartcustomer/dto/AgentTask.java`
- Create: `src/main/java/org/example/smartcustomer/dto/TaskResult.java`
- Create: `src/main/java/org/example/smartcustomer/dto/TaskGraph.java`
- Create: `src/main/java/org/example/smartcustomer/dto/GraphExecutionResult.java`

- [ ] **Step 1: 创建AgentTask.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentTask {
    
    private String taskId;
    private String toolName;
    private Map<String, Object> params;
    private List<String> dependencies;
    private TaskStatus status = TaskStatus.PENDING;
    private TaskResult result;
    
    public enum TaskStatus {
        PENDING, RUNNING, SUCCESS, FAILED, SKIPPED
    }
}
```

- [ ] **Step 2: 创建TaskResult.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class TaskResult {
    
    private String taskId;
    private Object data;
    private String error;
    private long executionTime;
}
```

- [ ] **Step 3: 创建TaskGraph.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.util.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class TaskGraph {
    
    private String graphId;
    private List<AgentTask> tasks;
    private Map<String, List<String>> edges; // taskId -> 依赖它的任务列表
    
    public List<List<AgentTask>> getExecutionLayers() {
        List<List<AgentTask>> layers = new ArrayList<>();
        Set<String> completed = new HashSet<>();
        
        while (completed.size() < tasks.size()) {
            List<AgentTask> layer = new ArrayList<>();
            
            for (AgentTask task : tasks) {
                if (completed.contains(task.getTaskId())) continue;
                
                boolean allDependenciesCompleted = true;
                for (String depId : task.getDependencies()) {
                    if (!completed.contains(depId)) {
                        allDependenciesCompleted = false;
                        break;
                    }
                }
                
                if (allDependenciesCompleted) {
                    layer.add(task);
                }
            }
            
            if (layer.isEmpty()) break; // 防止死循环
            
            layers.add(layer);
            for (AgentTask task : layer) {
                completed.add(task.getTaskId());
            }
        }
        
        return layers;
    }
    
    public AgentTask getTask(String taskId) {
        return tasks.stream()
            .filter(t -> t.getTaskId().equals(taskId))
            .findFirst()
            .orElse(null);
    }
}
```

- [ ] **Step 4: 创建GraphExecutionResult.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class GraphExecutionResult {
    
    private String graphId;
    private Map<String, TaskResult> results;
    private int successCount;
    private int failedCount;
    private int skippedCount;
    private long totalExecutionTime;
}
```

- [ ] **Step 5: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/dto/
git commit -m "feat: add TaskGraph DTOs"
```

---

## Task 2: 创建工具执行异常

**Files:**
- Create: `src/main/java/org/example/smartcustomer/exception/ToolExecutionException.java`
- Create: `src/main/java/org/example/smartcustomer/exception/TaskGraphException.java`

- [ ] **Step 1: 创建ToolExecutionException.java**

```java
package org.example.smartcustomer.exception;

import java.util.Map;

public class ToolExecutionException extends BusinessException {
    
    private String toolName;
    private Map<String, Object> params;
    
    public ToolExecutionException(String toolName, String message) {
        super("工具 " + toolName + " 执行失败: " + message, "TOOL_001");
        this.toolName = toolName;
    }
    
    public String getToolName() { return toolName; }
    public Map<String, Object> getParams() { return params; }
}
```

- [ ] **Step 2: 创建TaskGraphException.java**

```java
package org.example.smartcustomer.exception;

public class TaskGraphException extends BusinessException {
    
    private String graphId;
    private String taskId;
    
    public TaskGraphException(String graphId, String taskId, String message) {
        super("任务图 " + graphId + " 步骤 " + taskId + " 失败: " + message, "TASK_GRAPH_001");
        this.graphId = graphId;
        this.taskId = taskId;
    }
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/exception/
git commit -m "feat: add ToolExecution and TaskGraph exceptions"
```

---

## Task 3: 创建工具注册表

**Files:**
- Create: `src/main/java/org/example/smartcustomer/tools/ToolRegistry.java`
- Create: `src/main/java/org/example/smartcustomer/tools/ToolScanner.java`

- [ ] **Step 1: 创建ToolRegistry.java**

```java
package org.example.smartcustomer.tools;

import org.springframework.stereotype.Component;
import java.util.*;
import java.lang.reflect.Method;

@Component
public class ToolRegistry {
    
    private final Map<String, ToolInfo> tools = new HashMap<>();
    
    public void register(String name, Method method, Object instance, String description) {
        tools.put(name, new ToolInfo(name, method, instance, description));
    }
    
    public ToolInfo getTool(String name) {
        return tools.get(name);
    }
    
    public boolean hasTool(String name) {
        return tools.containsKey(name);
    }
    
    public Map<String, ToolInfo> getAllTools() {
        return new HashMap<>(tools);
    }
    
    public List<String> getToolNames() {
        return new ArrayList<>(tools.keySet());
    }
    
    public static class ToolInfo {
        private final String name;
        private final Method method;
        private final Object instance;
        private final String description;
        
        public ToolInfo(String name, Method method, Object instance, String description) {
            this.name = name;
            this.method = method;
            this.instance = instance;
            this.description = description;
        }
        
        public String getName() { return name; }
        public Method getMethod() { return method; }
        public Object getInstance() { return instance; }
        public String getDescription() { return description; }
    }
}
```

- [ ] **Step 2: 创建ToolScanner.java**

```java
package org.example.smartcustomer.tools;

import org.example.smartcustomer.annotation.Tool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import jakarta.annotation.PostConstruct;

import java.lang.reflect.Method;

@Component
public class ToolScanner {
    
    @Autowired
    private ApplicationContext applicationContext;
    
    @Autowired
    private ToolRegistry toolRegistry;
    
    @PostConstruct
    public void scanAndRegister() {
        String[] beanNames = applicationContext.getBeanNamesForType(Object.class);
        
        for (String beanName : beanNames) {
            Object bean = applicationContext.getBean(beanName);
            Class<?> clazz = bean.getClass();
            
            for (Method method : clazz.getDeclaredMethods()) {
                Tool toolAnnotation = method.getAnnotation(Tool.class);
                if (toolAnnotation != null) {
                    toolRegistry.register(
                        toolAnnotation.name(),
                        method,
                        bean,
                        toolAnnotation.description()
                    );
                }
            }
        }
    }
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/tools/ToolRegistry.java src/main/java/org/example/smartcustomer/tools/ToolScanner.java
git commit -m "feat: add ToolRegistry and ToolScanner"
```

---

## Task 4: 创建任务图执行引擎

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/TaskGraphExecutor.java`

- [ ] **Step 1: 创建TaskGraphExecutor.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.*;
import org.example.smartcustomer.exception.ToolExecutionException;
import org.example.smartcustomer.tools.ToolRegistry;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

@Service
public class TaskGraphExecutor {
    
    private final ExecutorService executor = Executors.newFixedThreadPool(10);
    private final ToolRegistry toolRegistry;
    
    public TaskGraphExecutor(ToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
    }
    
    public GraphExecutionResult execute(TaskGraph graph) {
        String graphId = graph.getGraphId();
        Map<String, TaskResult> results = new ConcurrentHashMap<>();
        long startTime = System.currentTimeMillis();
        
        // 生成分层执行计划
        List<List<AgentTask>> layers = graph.getExecutionLayers();
        
        // 逐层执行
        for (List<AgentTask> layer : layers) {
            // 同一层并发执行
            List<CompletableFuture<Void>> futures = layer.stream()
                .map(task -> CompletableFuture.runAsync(() -> {
                    executeTask(task, results, graph);
                }, executor))
                .collect(Collectors.toList());
            
            // 等待当前层完成
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        }
        
        // 统计结果
        int successCount = 0, failedCount = 0, skippedCount = 0;
        for (TaskResult result : results.values()) {
            if (result.getError() == null) successCount++;
            else if (result.getError().contains("跳过")) skippedCount++;
            else failedCount++;
        }
        
        return new GraphExecutionResult(
            graphId, results, successCount, failedCount, skippedCount,
            System.currentTimeMillis() - startTime
        );
    }
    
    private void executeTask(AgentTask task, Map<String, TaskResult> results, TaskGraph graph) {
        task.setStatus(AgentTask.TaskStatus.RUNNING);
        long startTime = System.currentTimeMillis();
        
        try {
            // 检查依赖是否成功
            if (!checkDependenciesSuccess(task, results, graph)) {
                task.setStatus(AgentTask.TaskStatus.SKIPPED);
                task.setResult(new TaskResult(task.getTaskId(), null, "依赖任务失败，跳过", 0L));
                results.put(task.getTaskId(), task.getResult());
                return;
            }
            
            // 解析参数（可能引用其他任务结果）
            Map<String, Object> resolvedParams = resolveParams(task.getParams(), results);
            
            // 执行工具
            Object data = executeTool(task.getToolName(), resolvedParams);
            
            // 记录成功
            task.setStatus(AgentTask.TaskStatus.SUCCESS);
            task.setResult(new TaskResult(task.getTaskId(), data, null, 
                System.currentTimeMillis() - startTime));
            
        } catch (Exception e) {
            task.setStatus(AgentTask.TaskStatus.FAILED);
            task.setResult(new TaskResult(task.getTaskId(), null, e.getMessage(),
                System.currentTimeMillis() - startTime));
        }
        
        results.put(task.getTaskId(), task.getResult());
    }
    
    private boolean checkDependenciesSuccess(AgentTask task, Map<String, TaskResult> results, TaskGraph graph) {
        for (String depId : task.getDependencies()) {
            TaskResult depResult = results.get(depId);
            if (depResult == null || depResult.getError() != null) {
                return false;
            }
        }
        return true;
    }
    
    private Map<String, Object> resolveParams(Map<String, Object> params, Map<String, TaskResult> results) {
        Map<String, Object> resolved = new HashMap<>();
        
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            Object value = entry.getValue();
            
            // 如果值是引用 "$taskId" 或 "$taskId.field"
            if (value instanceof String && ((String) value).startsWith("$")) {
                String ref = (String) value;
                String[] parts = ref.substring(1).split(".");
                String refTaskId = parts[0];
                
                TaskResult refResult = results.get(refTaskId);
                if (refResult != null && refResult.getData() != null) {
                    if (parts.length > 1 && refResult.getData() instanceof Map) {
                        value = ((Map<?, ?>) refResult.getData()).get(parts[1]);
                    } else {
                        value = refResult.getData();
                    }
                }
            }
            
            resolved.put(entry.getKey(), value);
        }
        
        return resolved;
    }
    
    private Object executeTool(String toolName, Map<String, Object> params) {
        ToolRegistry.ToolInfo toolInfo = toolRegistry.getTool(toolName);
        
        if (toolInfo == null) {
            throw new ToolExecutionException(toolName, "工具未注册");
        }
        
        try {
            Method method = toolInfo.getMethod();
            Object instance = toolInfo.getInstance();
            
            // 根据参数类型调用方法
            Class<?>[] paramTypes = method.getParameterTypes();
            Object[] args = new Object[paramTypes.length];
            
            for (int i = 0; i < paramTypes.length; i++) {
                String paramName = "arg" + i; // 简化处理
                if (params.containsKey(paramName)) {
                    args[i] = params.get(paramName);
                }
            }
            
            return method.invoke(instance, args);
            
        } catch (Exception e) {
            throw new ToolExecutionException(toolName, e.getMessage());
        }
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/TaskGraphExecutor.java
git commit -m "feat: add TaskGraphExecutor"
```

---

## Task 5: 创建任务规划服务

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/TaskPlannerService.java`

- [ ] **Step 1: 创建TaskPlannerService.java**

```java
package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.TaskGraph;
import org.example.smartcustomer.dto.AgentTask;
import org.example.smartcustomer.tools.ToolRegistry;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class TaskPlannerService {
    
    private final ChatClient chatClient;
    private final ToolRegistry toolRegistry;
    
    public TaskPlannerService(ChatClient chatClient, ToolRegistry toolRegistry) {
        this.chatClient = chatClient;
        this.toolRegistry = toolRegistry;
    }
    
    public TaskGraph planTasks(String userMessage, String jiraContent, String codeAnalysis) {
        // 构建提示词
        String prompt = buildPlanningPrompt(userMessage, jiraContent, codeAnalysis);
        
        // 调用大模型生成任务图JSON
        String response = chatClient.prompt()
            .user(prompt)
            .call()
            .content();
        
        // 解析JSON为TaskGraph
        return parseTaskGraph(response);
    }
    
    private String buildPlanningPrompt(String userMessage, String jiraContent, String codeAnalysis) {
        StringBuilder sb = new StringBuilder();
        
        sb.append("你是一个任务规划Agent。根据以下信息生成任务执行图。\n\n");
        
        sb.append("用户问题：\n").append(userMessage).append("\n\n");
        
        if (jiraContent != null) {
            sb.append("Jira单内容：\n").append(jiraContent).append("\n\n");
        }
        
        if (codeAnalysis != null) {
            sb.append("代码分析结果：\n").append(codeAnalysis).append("\n\n");
        }
        
        sb.append("可用工具：\n");
        for (String toolName : toolRegistry.getToolNames()) {
            ToolRegistry.ToolInfo tool = toolRegistry.getTool(toolName);
            sb.append("- ").append(toolName).append(": ").append(tool.getDescription()).append("\n");
        }
        
        sb.append("\n请生成任务图，输出JSON格式：\n");
        sb.append("{\"tasks\": [{\"taskId\":\"S1\",\"toolName\":\"工具名\",\"params\":{},\"dependencies\":[]}]}");
        
        return sb.toString();
    }
    
    private TaskGraph parseTaskGraph(String response) {
        TaskGraph graph = new TaskGraph();
        graph.setGraphId(UUID.randomUUID().toString());
        graph.setTasks(new ArrayList<>());
        
        // 简化JSON解析（实际应使用Jackson/Gson）
        Pattern taskPattern = Pattern.compile("\"taskId\":\"(\\w+)\".*\"toolName\":\"(\\w+)\"");
        Matcher matcher = taskPattern.matcher(response);
        
        while (matcher.find()) {
            AgentTask task = new AgentTask();
            task.setTaskId(matcher.group(1));
            task.setToolName(matcher.group(2));
            task.setParams(new HashMap<>());
            task.setDependencies(new ArrayList<>());
            graph.getTasks().add(task);
        }
        
        return graph;
    }
}
```

- [ ] **Step 2: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/service/TaskPlannerService.java
git commit -m "feat: add TaskPlannerService"
```

---

## Task 6: 创建执行控制器

**Files:**
- Create: `src/main/java/org/example/smartcustomer/dto/ExecutionConfirmRequest.java`
- Create: `src/main/java/org/example/smartcustomer/controller/ExecutionController.java`

- [ ] **Step 1: 创建ExecutionConfirmRequest.java**

```java
package org.example.smartcustomer.dto;

import lombok.Data;
import java.util.List;

@Data
public class ExecutionConfirmRequest {
    
    private String conversationId;
    private String graphId;
    private List<String> selectedSteps;
}
```

- [ ] **Step 2: 创建ExecutionController.java**

```java
package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.*;
import org.example.smartcustomer.service.TaskGraphExecutor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/execution")
public class ExecutionController {
    
    private final TaskGraphExecutor taskGraphExecutor;
    
    public ExecutionController(TaskGraphExecutor taskGraphExecutor) {
        this.taskGraphExecutor = taskGraphExecutor;
    }
    
    @PostMapping("/confirm")
    public ResponseEntity<GraphExecutionResult> confirmAndExecute(
            @RequestBody ExecutionConfirmRequest request) {
        
        // 获取保存的任务图（实际应从数据库获取）
        TaskGraph graph = getStoredGraph(request.getGraphId());
        
        // 过滤只执行选中的步骤
        TaskGraph filteredGraph = filterGraph(graph, request.getSelectedSteps());
        
        // 执行
        GraphExecutionResult result = taskGraphExecutor.execute(filteredGraph);
        
        return ResponseEntity.ok(result);
    }
    
    @GetMapping("/result/{graphId}")
    public ResponseEntity<GraphExecutionResult> getExecutionResult(@PathVariable String graphId) {
        // 实际应从数据库获取历史执行结果
        return ResponseEntity.ok(new GraphExecutionResult(graphId, new HashMap<>(), 0, 0, 0, 0L));
    }
    
    private TaskGraph getStoredGraph(String graphId) {
        // 简化实现，实际应从数据库获取
        return new TaskGraph();
    }
    
    private TaskGraph filterGraph(TaskGraph graph, List<String> selectedSteps) {
        TaskGraph filtered = new TaskGraph();
        filtered.setGraphId(graph.getGraphId());
        
        List<AgentTask> filteredTasks = graph.getTasks().stream()
            .filter(t -> selectedSteps.contains(t.getTaskId()))
            .collect(Collectors.toList());
        
        filtered.setTasks(filteredTasks);
        return filtered;
    }
}
```

- [ ] **Step 3: 提交变更**

```bash
git add src/main/java/org/example/smartcustomer/dto/ExecutionConfirmRequest.java src/main/java/org/example/smartcustomer/controller/ExecutionController.java
git commit -m "feat: add ExecutionController"
```

---

## Task 7: 验证任务图模块

**Files:**
- None

- [ ] **Step 1: 编译项目**

Run: `mvn clean compile`
Expected: BUILD SUCCESS

- [ ] **Step 2: 最终提交**

```bash
git add .
git commit -m "feat: complete Phase 7 - task graph orchestration module"
```

---

## 验收标准

1. 工具自动扫描注册
2. 任务图分层解析正确
3. 同层任务并发执行
4. 跨层任务串行执行
5. 依赖任务失败时后续任务跳过
6. 参数引用正确解析
7. 执行结果正确统计

---

## 下一阶段

完成本阶段后，进入 **Phase 8: 前端界面**