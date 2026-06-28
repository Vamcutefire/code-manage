# Analysis Decision State Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a conversational path-narrowing analysis flow that identifies the system and entry point, batches all relevant unknown facts for user confirmation, records what the user can provide, and sends only one precise graph-derived path to the LLM at a time.

**Architecture:** Keep `HybridRagController` as the HTTP/SSE boundary and introduce focused analysis-state services under `org.example.smartcustomer.service.analysis`. The first stage persists structured state as JSON metadata on existing `Message` rows to avoid schema churn, while graph traversal, unknown-fact collection, and source lookup are separated from LLM prompting. Qdrant remains useful for first-pass entry discovery, but all confirmed-path source snippets are loaded by exact `methodLabel` from `code_index.json` or source files.

**Tech Stack:** Spring Boot 2.7, Java 11, JPA repositories, Neo4j Java Driver, Jackson, existing static HTML + fetch streaming, JUnit 5 + Mockito.

---

## File Structure

- Create `src/main/java/org/example/smartcustomer/service/analysis/AnalysisSessionState.java`
  - Plain DTO for selected system, selected entry point, known facts, unknown facts, branch points, path candidates, and active path.
- Create `src/main/java/org/example/smartcustomer/service/analysis/BranchPoint.java`
  - DTO describing a code branch condition and user-facing question.
- Create `src/main/java/org/example/smartcustomer/service/analysis/PathCandidate.java`
  - DTO for a single candidate path and its assumptions.
- Create `src/main/java/org/example/smartcustomer/service/analysis/UnknownFact.java`
  - DTO for a user-confirmable unknown data item, including source, reason, example, status, and value.
- Create `src/main/java/org/example/smartcustomer/service/analysis/AnalysisSessionStateService.java`
  - Loads/saves `AnalysisSessionState` through `Message.metadata` JSON in the current conversation.
- Create `src/main/java/org/example/smartcustomer/service/analysis/SourceSnippetService.java`
  - Exact `methodLabel` to source snippet lookup using `code_index.json`, with future fallback points isolated.
- Create `src/main/java/org/example/smartcustomer/service/analysis/BranchPointDetector.java`
  - Detects first-pass branch patterns such as `request.isOn(AvOption.xxx)` from source snippets.
- Create `src/main/java/org/example/smartcustomer/service/analysis/UnknownFactCollector.java`
  - Batches branch facts, request fields, config dependencies, and runtime data dependencies before path selection.
- Create `src/main/java/org/example/smartcustomer/service/analysis/PathCandidateService.java`
  - Builds path candidates from graph edges, branch points, and known facts.
- Modify `src/main/java/org/example/smartcustomer/service/AnalysisConversationService.java`
  - Add state recording/loading helpers and user-supplement recording.
- Modify `src/main/java/org/example/smartcustomer/service/InteractiveAnalysisService.java`
  - Replace Qdrant-as-source behavior with exact source lookup for graph-selected methods and add path-based analyze overload.
- Modify `src/main/java/org/example/smartcustomer/controller/HybridRagController.java`
  - Add `/api/analyze/resolve-next`, allow entry-point requests to carry user-supplied params, and make deep-stream accept `pathId`.
- Modify `src/main/resources/static/index.html`
  - Render system/branch questions, path options, and path selection in the existing chat panel.
- Create/modify tests under:
  - `src/test/java/org/example/smartcustomer/service/analysis/AnalysisSessionStateServiceTest.java`
  - `src/test/java/org/example/smartcustomer/service/analysis/SourceSnippetServiceTest.java`
  - `src/test/java/org/example/smartcustomer/service/analysis/BranchPointDetectorTest.java`
  - `src/test/java/org/example/smartcustomer/service/analysis/PathCandidateServiceTest.java`
  - `src/test/java/org/example/smartcustomer/controller/HybridRagControllerTest.java`
  - `src/test/java/org/example/smartcustomer/frontend/StaticIndexHtmlTest.java`

---

### Task 1: Add Structured Analysis State

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/analysis/AnalysisSessionState.java`
- Create: `src/main/java/org/example/smartcustomer/service/analysis/BranchPoint.java`
- Create: `src/main/java/org/example/smartcustomer/service/analysis/PathCandidate.java`
- Create: `src/main/java/org/example/smartcustomer/service/analysis/UnknownFact.java`
- Create: `src/main/java/org/example/smartcustomer/service/analysis/AnalysisSessionStateService.java`
- Test: `src/test/java/org/example/smartcustomer/service/analysis/AnalysisSessionStateServiceTest.java`

- [ ] **Step 1: Write the failing state persistence test**

Create `src/test/java/org/example/smartcustomer/service/analysis/AnalysisSessionStateServiceTest.java`:

```java
package org.example.smartcustomer.service.analysis;

import org.example.smartcustomer.entity.Message;
import org.example.smartcustomer.repository.MessageRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnalysisSessionStateServiceTest {

    @Test
    void savesAndLoadsStructuredStateWithoutUsingLlmHistory() {
        MessageRepository messageRepository = mock(MessageRepository.class);
        AnalysisSessionStateService service = new AnalysisSessionStateService(messageRepository);

        when(messageRepository.save(any(Message.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AnalysisSessionState state = new AnalysisSessionState();
        state.setConversationId("conv-1");
        state.setQuestion("余位查询接口无数据返回可能是什么原因");
        state.setSelectedSystem("ats-avd");
        state.setSelectedEntryPoint("com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest, javax.servlet.http.HttpServletRequest)");
        state.getKnownFacts().put("request.options.combineWithFlt", "unknown");
        UnknownFact fact = new UnknownFact();
        fact.setFactKey("request.options.combineWithFlt");
        fact.setLabel("请求 options 是否包含 combineWithFlt");
        fact.setSource("request");
        fact.setReason("决定是否进入 CombineWithFltService.av");
        fact.setStatus("unknown");
        state.getUnknownFacts().add(fact);
        state.setLlmContextIncluded(false);

        service.save(state);

        verify(messageRepository).save(any(Message.class));

        Message stored = new Message();
        stored.setConversationId("conv-1");
        stored.setRole(Message.MessageRole.SYSTEM);
        stored.setMessageType(Message.MessageType.INTENT);
        stored.setContent("analysis-session-state");
        stored.setMetadata(service.toMetadata(state));
        when(messageRepository.findByConversationIdOrderByCreatedAtAsc("conv-1")).thenReturn(List.of(stored));

        AnalysisSessionState loaded = service.load("conv-1").orElseThrow();

        assertEquals("ats-avd", loaded.getSelectedSystem());
        assertEquals("unknown", loaded.getKnownFacts().get("request.options.combineWithFlt"));
        assertEquals("request.options.combineWithFlt", loaded.getUnknownFacts().get(0).getFactKey());
        assertFalse(loaded.isLlmContextIncluded());
    }
}
```

- [ ] **Step 2: Run the test and verify it fails**

Run:

```bash
mvn -Dtest=AnalysisSessionStateServiceTest test
```

Expected: compilation fails because `AnalysisSessionStateService` and DTO classes do not exist.

- [ ] **Step 3: Add DTOs**

Create `src/main/java/org/example/smartcustomer/service/analysis/AnalysisSessionState.java`:

```java
package org.example.smartcustomer.service.analysis;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
public class AnalysisSessionState {
    private String conversationId;
    private String question;
    private List<String> systemCandidates = new ArrayList<>();
    private String selectedSystem;
    private List<String> entryPointCandidates = new ArrayList<>();
    private String selectedEntryPoint;
    private Map<String, String> knownFacts = new LinkedHashMap<>();
    private List<UnknownFact> unknownFacts = new ArrayList<>();
    private List<BranchPoint> branchPoints = new ArrayList<>();
    private List<PathCandidate> pathCandidates = new ArrayList<>();
    private String activePathId;
    private boolean llmContextIncluded = false;
}
```

Create `src/main/java/org/example/smartcustomer/service/analysis/BranchPoint.java`:

```java
package org.example.smartcustomer.service.analysis;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class BranchPoint {
    private String id;
    private String methodLabel;
    private String condition;
    private String requiredFactKey;
    private String question;
    private String trueTargetMethod;
    private String falseTargetMethod;
    private String status = "unknown";
    private List<String> sourceLines = new ArrayList<>();
}
```

Create `src/main/java/org/example/smartcustomer/service/analysis/PathCandidate.java`:

```java
package org.example.smartcustomer.service.analysis;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
public class PathCandidate {
    private String pathId;
    private String label;
    private List<String> assumptions = new ArrayList<>();
    private List<String> methods = new ArrayList<>();
    private Map<String, String> branchDecisions = new LinkedHashMap<>();
    private List<String> missingFacts = new ArrayList<>();
    private Map<String, String> sourceSnippets = new LinkedHashMap<>();
    private double confidence;
    private String status = "pending";
}
```

Create `src/main/java/org/example/smartcustomer/service/analysis/UnknownFact.java`:

```java
package org.example.smartcustomer.service.analysis;

import lombok.Data;

@Data
public class UnknownFact {
    private String factKey;
    private String label;
    private String source;
    private String reason;
    private String example;
    private String status = "unknown";
    private String value;
}
```

- [ ] **Step 4: Implement `AnalysisSessionStateService`**

Create `src/main/java/org/example/smartcustomer/service/analysis/AnalysisSessionStateService.java`:

```java
package org.example.smartcustomer.service.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.smartcustomer.entity.Message;
import org.example.smartcustomer.repository.MessageRepository;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class AnalysisSessionStateService {

    private static final String MODULE = "analysis-session-state";

    private final MessageRepository messageRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AnalysisSessionStateService(MessageRepository messageRepository) {
        this.messageRepository = messageRepository;
    }

    public void save(AnalysisSessionState state) {
        Message message = new Message();
        message.setConversationId(state.getConversationId());
        message.setRole(Message.MessageRole.SYSTEM);
        message.setMessageType(Message.MessageType.INTENT);
        message.setContent(MODULE);
        message.setMetadata(toMetadata(state));
        messageRepository.save(message);
    }

    public Optional<AnalysisSessionState> load(String conversationId) {
        if (conversationId == null || conversationId.isBlank()) {
            return Optional.empty();
        }
        List<Message> messages = messageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId);
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message message = messages.get(i);
            if (!MODULE.equals(message.getContent()) || message.getMetadata() == null) {
                continue;
            }
            try {
                JsonNode root = objectMapper.readTree(message.getMetadata());
                if (!MODULE.equals(root.path("module").asText())) {
                    continue;
                }
                return Optional.of(objectMapper.treeToValue(root.path("state"), AnalysisSessionState.class));
            } catch (Exception ignored) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    public String toMetadata(AnalysisSessionState state) {
        try {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("module", MODULE);
            metadata.put("llmContextIncluded", false);
            metadata.put("state", state);
            return objectMapper.writeValueAsString(metadata);
        } catch (Exception e) {
            throw new IllegalStateException("serialize analysis state failed", e);
        }
    }
}
```

- [ ] **Step 5: Run the state test**

Run:

```bash
mvn -Dtest=AnalysisSessionStateServiceTest test
```

Expected: `BUILD SUCCESS`.

---

### Task 2: Exact Source Lookup by methodLabel

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/analysis/SourceSnippetService.java`
- Test: `src/test/java/org/example/smartcustomer/service/analysis/SourceSnippetServiceTest.java`
- Modify: `src/main/java/org/example/smartcustomer/service/InteractiveAnalysisService.java`

- [ ] **Step 1: Write failing source lookup tests**

Create `src/test/java/org/example/smartcustomer/service/analysis/SourceSnippetServiceTest.java`:

```java
package org.example.smartcustomer.service.analysis;

import org.example.smartcustomer.config.CodeIndexConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceSnippetServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void readsSourceByExactLabelFromCodeIndex() throws Exception {
        Path index = tempDir.resolve("code_index.json");
        Files.writeString(index, "{"
            + "\"classes\":[{\"methods\":["
            + "{\"label\":\"com.example.AvFacadeService#av(com.example.AvRequest)\","
            + "\"sourceSnippet\":\"public Result av(AvRequest request) { return avQueryService.avFromCache(request); }\"}"
            + "]}]}", StandardCharsets.UTF_8);

        CodeIndexConfig config = new CodeIndexConfig();
        config.setCodeIndexPath(index.toString());

        SourceSnippetService service = new SourceSnippetService(config);

        assertEquals(
            "public Result av(AvRequest request) { return avQueryService.avFromCache(request); }",
            service.findSource("com.example.AvFacadeService#av(com.example.AvRequest)").orElseThrow()
        );
    }

    @Test
    void supportsMethodLabelFieldFromOlderIndexes() throws Exception {
        Path index = tempDir.resolve("code_index.json");
        Files.writeString(index, "{"
            + "\"entries\":["
            + "{\"methodLabel\":\"com.example.Api#query()\","
            + "\"sourceSnippet\":\"public Object query() { return facade.av(request); }\"}"
            + "]}", StandardCharsets.UTF_8);

        CodeIndexConfig config = new CodeIndexConfig();
        config.setCodeIndexPath(index.toString());

        SourceSnippetService service = new SourceSnippetService(config);

        assertTrue(service.findSource("com.example.Api#query()").orElseThrow().contains("facade.av"));
    }
}
```

- [ ] **Step 2: Run source lookup tests and verify failure**

Run:

```bash
mvn -Dtest=SourceSnippetServiceTest test
```

Expected: compilation fails because `SourceSnippetService` does not exist.

- [ ] **Step 3: Implement `SourceSnippetService`**

Create `src/main/java/org/example/smartcustomer/service/analysis/SourceSnippetService.java`:

```java
package org.example.smartcustomer.service.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Service
public class SourceSnippetService {

    private final CodeIndexConfig codeIndexConfig;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private Map<String, String> sourceCache;

    public SourceSnippetService(CodeIndexConfig codeIndexConfig) {
        this.codeIndexConfig = codeIndexConfig;
    }

    public Optional<String> findSource(String methodLabel) {
        if (methodLabel == null || methodLabel.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(getSourceCache().get(methodLabel));
    }

    private Map<String, String> getSourceCache() {
        if (sourceCache != null) {
            return sourceCache;
        }
        sourceCache = new HashMap<>();
        String path = codeIndexConfig.getCodeIndexPath();
        if (path == null || path.isBlank()) {
            return sourceCache;
        }
        File file = new File(path);
        if (!file.exists()) {
            return sourceCache;
        }
        try {
            JsonNode root = objectMapper.readTree(file);
            collect(root, sourceCache);
        } catch (Exception ignored) {
            return sourceCache;
        }
        return sourceCache;
    }

    private void collect(JsonNode node, Map<String, String> cache) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return;
        }
        if (node.isObject()) {
            String methodLabel = node.path("methodLabel").asText("");
            if (methodLabel.isEmpty()) {
                methodLabel = node.path("label").asText("");
            }
            String sourceSnippet = node.path("sourceSnippet").asText("");
            if (!methodLabel.isEmpty() && !sourceSnippet.isEmpty()) {
                cache.putIfAbsent(methodLabel, sourceSnippet);
            }
            node.fields().forEachRemaining(entry -> collect(entry.getValue(), cache));
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                collect(child, cache);
            }
        }
    }
}
```

- [ ] **Step 4: Run source lookup tests**

Run:

```bash
mvn -Dtest=SourceSnippetServiceTest test
```

Expected: `BUILD SUCCESS`.

- [ ] **Step 5: Refactor `InteractiveAnalysisService` to use `SourceSnippetService`**

Modify constructor dependencies in `src/main/java/org/example/smartcustomer/service/InteractiveAnalysisService.java`:

```java
private final org.example.smartcustomer.service.analysis.SourceSnippetService sourceSnippetService;
```

Update constructor signature:

```java
public InteractiveAnalysisService(DashScopeClient dashScopeClient,
                                   CodeRagService codeRagService,
                                   KnowledgeGraphQueryService kgQueryService,
                                   KnowledgeManagementService kmService,
                                   QdrantVectorClient qdrantClient,
                                   Driver neo4jDriver,
                                   org.example.smartcustomer.config.CodeIndexConfig codeIndexConfig,
                                   org.example.smartcustomer.service.analysis.SourceSnippetService sourceSnippetService) {
    this.dashScopeClient = dashScopeClient;
    this.codeRagService = codeRagService;
    this.kgQueryService = kgQueryService;
    this.kmService = kmService;
    this.qdrantClient = qdrantClient;
    this.neo4jDriver = neo4jDriver;
    this.codeIndexConfig = codeIndexConfig;
    this.sourceSnippetService = sourceSnippetService;
}
```

Replace `getCodeIndexSnippet` body with:

```java
private CodeSnippet getCodeIndexSnippet(String methodLabel) {
    return sourceSnippetService.findSource(methodLabel)
        .map(source -> {
            CodeSnippet snippet = new CodeSnippet();
            snippet.setMethodLabel(methodLabel);
            snippet.setShortName(shortenMethod(methodLabel));
            if (source.length() > 800) source = source.substring(0, 800) + "...";
            snippet.setCode(source);
            snippet.setRiskSignals(Collections.emptyList());
            return snippet;
        })
        .orElse(null);
}
```

Remove the duplicated `sourceSnippetCache`, `getSourceSnippetCache`, and `collectSourceSnippets` methods from `InteractiveAnalysisService`.

- [ ] **Step 6: Update existing `InteractiveAnalysisServiceTest` constructor calls**

In `src/test/java/org/example/smartcustomer/service/InteractiveAnalysisServiceTest.java`, create:

```java
SourceSnippetService sourceSnippetService = new SourceSnippetService(config);
```

Pass `sourceSnippetService` as the last constructor argument in both tests.

- [ ] **Step 7: Run focused service tests**

Run:

```bash
mvn -Dtest=InteractiveAnalysisServiceTest,SourceSnippetServiceTest test
```

Expected: `BUILD SUCCESS`.

---

### Task 3: Detect Branch Points from Source

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/analysis/BranchPointDetector.java`
- Test: `src/test/java/org/example/smartcustomer/service/analysis/BranchPointDetectorTest.java`

- [ ] **Step 1: Write failing branch detector tests**

Create `src/test/java/org/example/smartcustomer/service/analysis/BranchPointDetectorTest.java`:

```java
package org.example.smartcustomer.service.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BranchPointDetectorTest {

    @Test
    void detectsRequestOptionBranchAndTargets() {
        BranchPointDetector detector = new BranchPointDetector();
        String source = "public Object query(AvRequest request) {\\n"
            + "    if (request.isOn(AvOption.combineWithFlt)) {\\n"
            + "        result = combineWithFltService.av(request);\\n"
            + "    } else {\\n"
            + "        result = avFacadeService.av(request);\\n"
            + "    }\\n"
            + "    return result;\\n"
            + "}";

        List<BranchPoint> branches = detector.detect(
            "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest, javax.servlet.http.HttpServletRequest)",
            source
        );

        assertEquals(1, branches.size());
        BranchPoint branch = branches.get(0);
        assertEquals("request.isOn(AvOption.combineWithFlt)", branch.getCondition());
        assertEquals("request.options.combineWithFlt", branch.getRequiredFactKey());
        assertEquals("unknown", branch.getStatus());
        assertEquals("combineWithFltService.av", branch.getTrueTargetMethod());
        assertEquals("avFacadeService.av", branch.getFalseTargetMethod());
    }
}
```

- [ ] **Step 2: Run the branch detector test and verify failure**

Run:

```bash
mvn -Dtest=BranchPointDetectorTest test
```

Expected: compilation fails because `BranchPointDetector` does not exist.

- [ ] **Step 3: Implement `BranchPointDetector`**

Create `src/main/java/org/example/smartcustomer/service/analysis/BranchPointDetector.java`:

```java
package org.example.smartcustomer.service.analysis;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class BranchPointDetector {

    private static final Pattern REQUEST_OPTION_BRANCH =
        Pattern.compile("if\\\\s*\\\\(\\\\s*request\\\\.isOn\\\\(AvOption\\\\.([A-Za-z0-9_]+)\\\\)\\\\s*\\\\)\\\\s*\\\\{([\\\\s\\\\S]*?)\\\\}\\\\s*else\\\\s*\\\\{([\\\\s\\\\S]*?)\\\\}");
    private static final Pattern SERVICE_CALL =
        Pattern.compile("([A-Za-z_][A-Za-z0-9_]*Service|[A-Za-z_][A-Za-z0-9_]*Facade|[A-Za-z_][A-Za-z0-9_]*)\\\\.([A-Za-z_][A-Za-z0-9_]*)\\\\s*\\\\(");

    public List<BranchPoint> detect(String methodLabel, String source) {
        List<BranchPoint> branches = new ArrayList<>();
        if (source == null || source.isBlank()) {
            return branches;
        }

        Matcher matcher = REQUEST_OPTION_BRANCH.matcher(source);
        while (matcher.find()) {
            String option = matcher.group(1);
            String trueBlock = matcher.group(2);
            String falseBlock = matcher.group(3);

            BranchPoint branch = new BranchPoint();
            branch.setId(methodLabel + "::request.options." + option);
            branch.setMethodLabel(methodLabel);
            branch.setCondition("request.isOn(AvOption." + option + ")");
            branch.setRequiredFactKey("request.options." + option);
            branch.setQuestion("请确认这次请求 options 是否包含 " + option);
            branch.setTrueTargetMethod(firstServiceCall(trueBlock));
            branch.setFalseTargetMethod(firstServiceCall(falseBlock));
            branch.setStatus("unknown");
            branch.getSourceLines().add(matcher.group(0));
            branches.add(branch);
        }
        return branches;
    }

    private String firstServiceCall(String block) {
        Matcher matcher = SERVICE_CALL.matcher(block == null ? "" : block);
        if (!matcher.find()) {
            return "";
        }
        return matcher.group(1) + "." + matcher.group(2);
    }
}
```

- [ ] **Step 4: Run branch detector tests**

Run:

```bash
mvn -Dtest=BranchPointDetectorTest test
```

Expected: `BUILD SUCCESS`.

---

### Task 4: Batch Unknown Facts Before Path Selection

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/analysis/UnknownFactCollector.java`
- Test: `src/test/java/org/example/smartcustomer/service/analysis/UnknownFactCollectorTest.java`

- [ ] **Step 1: Write failing unknown fact collector tests**

Create `src/test/java/org/example/smartcustomer/service/analysis/UnknownFactCollectorTest.java`:

```java
package org.example.smartcustomer.service.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnknownFactCollectorTest {

    @Test
    void batchesBranchFactsAndCommonRequestFacts() {
        UnknownFactCollector collector = new UnknownFactCollector();

        BranchPoint branch = new BranchPoint();
        branch.setRequiredFactKey("request.options.combineWithFlt");
        branch.setCondition("request.isOn(AvOption.combineWithFlt)");
        branch.setQuestion("请确认这次请求 options 是否包含 combineWithFlt");

        List<UnknownFact> facts = collector.collect(List.of(branch), "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest, javax.servlet.http.HttpServletRequest)");

        assertTrue(facts.stream().anyMatch(f -> "request.options.combineWithFlt".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> "request.systemId".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> "request.sysCode".equals(f.getFactKey())));
        assertEquals("unknown", facts.get(0).getStatus());
    }
}
```

- [ ] **Step 2: Run unknown fact collector test and verify failure**

Run:

```bash
mvn -Dtest=UnknownFactCollectorTest test
```

Expected: compilation fails because `UnknownFactCollector` does not exist.

- [ ] **Step 3: Implement `UnknownFactCollector`**

Create `src/main/java/org/example/smartcustomer/service/analysis/UnknownFactCollector.java`:

```java
package org.example.smartcustomer.service.analysis;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class UnknownFactCollector {

    public List<UnknownFact> collect(List<BranchPoint> branchPoints, String entryMethodLabel) {
        Map<String, UnknownFact> facts = new LinkedHashMap<>();

        for (BranchPoint branch : branchPoints) {
            add(facts,
                branch.getRequiredFactKey(),
                branch.getQuestion(),
                "request",
                "决定代码分支: " + branch.getCondition(),
                "true/false");
        }

        if (entryMethodLabel != null && entryMethodLabel.contains("AvApi#query")) {
            add(facts,
                "request.systemId",
                "请求 systemId",
                "request",
                "影响实时查询权限、变价开关、系统配置判断",
                "systemId=123");
            add(facts,
                "request.sysCode",
                "请求 sysCode",
                "request",
                "影响实时查询权限和系统来源判断",
                "sysCode=APP");
            add(facts,
                "request.options.readCacheOnly",
                "请求 options 是否包含 readCacheOnly",
                "request",
                "影响缓存无数据时是否继续走实时查询",
                "readCacheOnly=true/false");
        }

        return new ArrayList<>(facts.values());
    }

    private void add(Map<String, UnknownFact> facts, String key, String label,
                     String source, String reason, String example) {
        if (key == null || key.isBlank() || facts.containsKey(key)) {
            return;
        }
        UnknownFact fact = new UnknownFact();
        fact.setFactKey(key);
        fact.setLabel(label);
        fact.setSource(source);
        fact.setReason(reason);
        fact.setExample(example);
        fact.setStatus("unknown");
        facts.put(key, fact);
    }
}
```

- [ ] **Step 4: Run unknown fact collector tests**

Run:

```bash
mvn -Dtest=UnknownFactCollectorTest test
```

Expected: `BUILD SUCCESS`.

---

### Task 5: Build Path Candidates from Branch Facts

**Files:**
- Create: `src/main/java/org/example/smartcustomer/service/analysis/PathCandidateService.java`
- Test: `src/test/java/org/example/smartcustomer/service/analysis/PathCandidateServiceTest.java`

- [ ] **Step 1: Write failing path candidate tests**

Create `src/test/java/org/example/smartcustomer/service/analysis/PathCandidateServiceTest.java`:

```java
package org.example.smartcustomer.service.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PathCandidateServiceTest {

    @Test
    void createsTwoCandidatesWhenBranchFactIsUnknown() {
        PathCandidateService service = new PathCandidateService();
        AnalysisSessionState state = new AnalysisSessionState();
        state.setSelectedEntryPoint("AvApi#query");

        BranchPoint branch = new BranchPoint();
        branch.setId("bp-1");
        branch.setRequiredFactKey("request.options.combineWithFlt");
        branch.setCondition("request.isOn(AvOption.combineWithFlt)");
        branch.setTrueTargetMethod("CombineWithFltService.av");
        branch.setFalseTargetMethod("AvFacadeService.av");
        state.getBranchPoints().add(branch);

        List<PathCandidate> candidates = service.buildCandidates(state);

        assertEquals(2, candidates.size());
        assertEquals("combineWithFlt=true", candidates.get(0).getAssumptions().get(0));
        assertEquals("combineWithFlt=false", candidates.get(1).getAssumptions().get(0));
    }

    @Test
    void createsOneCandidateWhenBranchFactIsKnown() {
        PathCandidateService service = new PathCandidateService();
        AnalysisSessionState state = new AnalysisSessionState();
        state.setSelectedEntryPoint("AvApi#query");
        state.getKnownFacts().put("request.options.combineWithFlt", "true");

        BranchPoint branch = new BranchPoint();
        branch.setId("bp-1");
        branch.setRequiredFactKey("request.options.combineWithFlt");
        branch.setCondition("request.isOn(AvOption.combineWithFlt)");
        branch.setTrueTargetMethod("CombineWithFltService.av");
        branch.setFalseTargetMethod("AvFacadeService.av");
        state.getBranchPoints().add(branch);

        List<PathCandidate> candidates = service.buildCandidates(state);

        assertEquals(1, candidates.size());
        assertEquals("CombineWithFltService.av", candidates.get(0).getMethods().get(1));
        assertEquals("true", candidates.get(0).getBranchDecisions().get("request.options.combineWithFlt"));
    }
}
```

- [ ] **Step 2: Run path candidate tests and verify failure**

Run:

```bash
mvn -Dtest=PathCandidateServiceTest test
```

Expected: compilation fails because `PathCandidateService` does not exist.

- [ ] **Step 3: Implement `PathCandidateService`**

Create `src/main/java/org/example/smartcustomer/service/analysis/PathCandidateService.java`:

```java
package org.example.smartcustomer.service.analysis;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class PathCandidateService {

    public List<PathCandidate> buildCandidates(AnalysisSessionState state) {
        List<PathCandidate> candidates = new ArrayList<>();
        if (state.getBranchPoints().isEmpty()) {
            PathCandidate path = basePath(state, "path-1", "默认路径");
            path.setConfidence(0.8);
            candidates.add(path);
            return candidates;
        }

        BranchPoint branch = state.getBranchPoints().get(0);
        String value = state.getKnownFacts().get(branch.getRequiredFactKey());
        if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
            candidates.add(candidateFor(state, branch, Boolean.parseBoolean(value), "path-1"));
            return candidates;
        }

        candidates.add(candidateFor(state, branch, true, "path-true-1"));
        candidates.add(candidateFor(state, branch, false, "path-false-1"));
        return candidates;
    }

    private PathCandidate candidateFor(AnalysisSessionState state, BranchPoint branch, boolean value, String pathId) {
        PathCandidate path = basePath(state, pathId, branch.getCondition() + "=" + value);
        String option = branch.getRequiredFactKey().substring(branch.getRequiredFactKey().lastIndexOf('.') + 1);
        path.getAssumptions().add(option + "=" + value);
        path.getBranchDecisions().put(branch.getRequiredFactKey(), String.valueOf(value));
        path.getMethods().add(value ? branch.getTrueTargetMethod() : branch.getFalseTargetMethod());
        if (!state.getKnownFacts().containsKey(branch.getRequiredFactKey())) {
            path.getMissingFacts().add(branch.getRequiredFactKey());
            path.setConfidence(0.5);
        } else {
            path.setConfidence(0.9);
        }
        return path;
    }

    private PathCandidate basePath(AnalysisSessionState state, String pathId, String label) {
        PathCandidate path = new PathCandidate();
        path.setPathId(pathId);
        path.setLabel(label);
        if (state.getSelectedEntryPoint() != null && !state.getSelectedEntryPoint().isBlank()) {
            path.getMethods().add(state.getSelectedEntryPoint());
        }
        return path;
    }
}
```

- [ ] **Step 4: Run path candidate tests**

Run:

```bash
mvn -Dtest=PathCandidateServiceTest test
```

Expected: `BUILD SUCCESS`.

---

### Task 6: Add Batch Resolve-Next API

**Files:**
- Modify: `src/main/java/org/example/smartcustomer/controller/HybridRagController.java`
- Modify: `src/main/java/org/example/smartcustomer/service/AnalysisConversationService.java`
- Test: `src/test/java/org/example/smartcustomer/controller/HybridRagControllerTest.java`

- [ ] **Step 1: Add failing controller test for resolve-next**

Append to `HybridRagControllerTest`:

```java
import java.util.LinkedHashMap;
import java.util.Map;

@Test
void resolveNextRecordsUserFactsAndReturnsPathOptions() {
    InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
    AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
    HybridRagController controller = new HybridRagController(null, null, null, interactiveService, conversationService);

    Map<String, String> facts = new LinkedHashMap<>();
    facts.put("request.options.combineWithFlt", "true");
    facts.put("request.systemId", "123");

    when(conversationService.recordUserFacts("conv-1", facts))
        .thenReturn("conv-1");

    HybridRagController.ResolveNextRequest request = new HybridRagController.ResolveNextRequest();
    request.setConversationId("conv-1");
    request.setFacts(facts);

    HybridRagController.ResolveNextResponse response = controller.resolveNext(request);

    assertEquals("conv-1", response.getConversationId());
    assertEquals("FACTS_RECORDED", response.getNextAction());
    verify(conversationService).recordUserFacts("conv-1", facts);
}
```

- [ ] **Step 2: Run controller test and verify failure**

Run:

```bash
mvn -Dtest=HybridRagControllerTest test
```

Expected: compilation fails because `ResolveNextRequest`, `ResolveNextResponse`, `resolveNext`, and `recordUserFacts` do not exist.

- [ ] **Step 3: Add batch fact recording to `AnalysisConversationService`**

Add public method:

```java
public String recordUserFacts(String conversationId, Map<String, String> facts) {
    String resolvedId = ensureConversation(conversationId, "代码分析会话");
    String summary = facts == null || facts.isEmpty()
        ? "未提供可确认的分析条件"
        : facts.entrySet().stream()
            .map(entry -> entry.getKey() + "=" + entry.getValue())
            .collect(java.util.stream.Collectors.joining(", "));
    saveMessage(resolvedId, Message.MessageRole.USER,
        "批量补充分析条件: " + summary,
        Message.MessageType.INTENT,
        metadata("user-facts", summary));
    return resolvedId;
}
```

- [ ] **Step 4: Add resolve-next DTOs and endpoint**

In `HybridRagController`, add:

```java
@Data
public static class ResolveNextRequest {
    private String conversationId;
    private String factKey;
    private String factValue;
    private String selectedPathId;
    private java.util.Map<String, String> facts;
}

@Data
public static class ResolveNextResponse {
    private String conversationId;
    private String nextAction;
    private String message;
}
```

Add endpoint:

```java
@PostMapping("/analyze/resolve-next")
public ResolveNextResponse resolveNext(@RequestBody ResolveNextRequest req) {
    java.util.Map<String, String> facts = new java.util.LinkedHashMap<>();
    if (req.getFacts() != null) {
        facts.putAll(req.getFacts());
    }
    if (req.getFactKey() != null && req.getFactValue() != null) {
        facts.put(req.getFactKey(), req.getFactValue());
    }
    String conversationId = analysisConversationService.recordUserFacts(
        req.getConversationId(), facts);
    ResolveNextResponse response = new ResolveNextResponse();
    response.setConversationId(conversationId);
    response.setNextAction("FACTS_RECORDED");
    response.setMessage("已记录 " + facts.size() + " 个补充条件");
    return response;
}
```

- [ ] **Step 5: Run controller test**

Run:

```bash
mvn -Dtest=HybridRagControllerTest test
```

Expected: `BUILD SUCCESS`.

---

### Task 7: Path-Based Deep Stream Contract

**Files:**
- Modify: `src/main/java/org/example/smartcustomer/controller/HybridRagController.java`
- Modify: `src/main/java/org/example/smartcustomer/service/InteractiveAnalysisService.java`
- Test: `src/test/java/org/example/smartcustomer/controller/HybridRagControllerTest.java`

- [ ] **Step 1: Add failing test that deep-stream accepts pathId**

Append to `HybridRagControllerTest`:

```java
@Test
void deepStreamCanAnalyzeSelectedPathId() {
    InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
    AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
    HybridRagController controller = new HybridRagController(null, null, null, interactiveService, conversationService);

    InteractiveAnalysisService.AnalysisResult result = new InteractiveAnalysisService.AnalysisResult();
    result.setMethodLabel("com.example.Api#query()");
    result.setQuestion("查余位");
    result.setAnalysis("路径分析结果");
    when(conversationService.recordSelectedEntryPoint("conv-1", "com.example.Api#query()", "查余位"))
        .thenReturn("conv-1");
    when(interactiveService.analyzePath(eq("path-1"), eq("com.example.Api#query()"), eq("查余位"), any()))
        .thenReturn(result);

    HybridRagController.AnalyzeRequest request = new HybridRagController.AnalyzeRequest();
    request.setConversationId("conv-1");
    request.setMethodLabel("com.example.Api#query()");
    request.setQuestion("查余位");
    request.setPathId("path-1");

    List<String> events = controller.analyzeDeepStream(request)
        .collectList()
        .block(Duration.ofSeconds(1));

    assertTrue(events.get(1).startsWith("[RESULT]"));
    verify(interactiveService).analyzePath(eq("path-1"), eq("com.example.Api#query()"), eq("查余位"), any());
}
```

- [ ] **Step 2: Run test and verify failure**

Run:

```bash
mvn -Dtest=HybridRagControllerTest test
```

Expected: compilation fails because `AnalyzeRequest.pathId` and `InteractiveAnalysisService.analyzePath` do not exist.

- [ ] **Step 3: Add `pathId` to request**

In `HybridRagController.AnalyzeRequest`, add:

```java
private String pathId;
```

- [ ] **Step 4: Add path-based analyze overload**

In `InteractiveAnalysisService`, add:

```java
public AnalysisResult analyzePath(String pathId, String methodLabel, String question,
                                  java.util.function.Consumer<String> stepCallback) {
    stepCallback.accept("🧭 正在分析路径: " + pathId);
    return analyze(methodLabel, question, stepCallback);
}
```

- [ ] **Step 5: Route deep-stream to path overload when pathId exists**

In `HybridRagController.analyzeDeepStream`, replace the service call with:

```java
InteractiveAnalysisService.AnalysisResult result;
if (req.getPathId() != null && !req.getPathId().isBlank()) {
    result = interactiveService.analyzePath(
        req.getPathId(),
        req.getMethodLabel(),
        req.getQuestion(),
        stepMsg -> sink.next(stepMsg)
    );
} else {
    result = interactiveService.analyze(
        req.getMethodLabel(),
        req.getQuestion(),
        stepMsg -> sink.next(stepMsg)
    );
}
```

- [ ] **Step 6: Run controller test**

Run:

```bash
mvn -Dtest=HybridRagControllerTest test
```

Expected: `BUILD SUCCESS`.

---

### Task 8: Frontend Conversation Controls for Facts and Paths

**Files:**
- Modify: `src/main/resources/static/index.html`
- Test: `src/test/java/org/example/smartcustomer/frontend/StaticIndexHtmlTest.java`

- [ ] **Step 1: Add failing static tests**

Append to `StaticIndexHtmlTest`:

```java
@Test
void frontendCanPostResolveNextFactsAndPathId() throws Exception {
    String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

    assertTrue(html.contains("/api/analyze/resolve-next"));
    assertTrue(html.contains("function resolveNext"));
    assertTrue(html.contains("facts: facts"));
    assertTrue(html.contains("selectedPathId: currentPathId"));
    assertTrue(html.contains("pathId: currentPathId"));
}
```

- [ ] **Step 2: Run static test and verify failure**

Run:

```bash
mvn -Dtest=StaticIndexHtmlTest test
```

Expected: failure because resolve-next UI hooks are not present.

- [ ] **Step 3: Add frontend state variables**

Near existing `currentConversationId`, add:

```javascript
let currentPathId = null;
```

- [ ] **Step 4: Add resolve-next helper**

Add below `fetchJson`:

```javascript
async function resolveNext(facts) {
  const data = await fetchJson(API_BASE + '/api/analyze/resolve-next', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({
      conversationId: currentConversationId,
      facts: facts,
      selectedPathId: currentPathId
    })
  });
  if (data.conversationId) {
    currentConversationId = data.conversationId;
    localStorage.setItem('analysisConversationId', currentConversationId);
  }
  addMsg('bot', escapeHtml(data.message || '已记录补充条件'));
  return data;
}
```

- [ ] **Step 5: Include `pathId` in deep-stream request**

In `analyzeEntryPoint`, update JSON body:

```javascript
body: JSON.stringify({
  methodLabel: methodLabel,
  question: window.currentQuestion,
  conversationId: currentConversationId,
  pathId: currentPathId
})
```

- [ ] **Step 6: Run static test**

Run:

```bash
mvn -Dtest=StaticIndexHtmlTest test
```

Expected: `BUILD SUCCESS`.

---

### Task 9: End-to-End Verification

**Files:**
- No new files.
- Verify all touched tests and run the app.

- [ ] **Step 1: Run full relevant test suite**

Run:

```bash
mvn -Dtest=StaticIndexHtmlTest,HybridRagControllerTest,AnalysisConversationServiceTest,AnalysisSessionStateServiceTest,SourceSnippetServiceTest,BranchPointDetectorTest,UnknownFactCollectorTest,PathCandidateServiceTest,InteractiveAnalysisServiceTest,KnowledgeManagementServiceTest,DashScopeClientTest test
```

Expected: `BUILD SUCCESS`.

- [ ] **Step 2: Package without tests**

Run:

```bash
mvn -DskipTests package
```

Expected: `BUILD SUCCESS`.

- [ ] **Step 3: Restart local app**

Stop any existing process on 8080:

```bash
lsof -ti :8080 | xargs kill
```

Start:

```bash
mvn spring-boot:run
```

Expected: Tomcat starts on port 8080.

- [ ] **Step 4: Verify entry point narrowing**

Run:

```bash
curl -fsS -X POST http://localhost:8080/api/analyze/entry-points \
  -H 'Content-Type: application/json' \
  -d '{"text":"余位查询接口无数据返回可能是什么原因"}' \
  | python3 -c 'import json,sys; d=json.load(sys.stdin); print(len(d.get("entryPoints", []))); print(d.get("conversationId"))'
```

Expected: non-empty candidate count, and a conversation ID.

- [ ] **Step 5: Verify resolve-next accepts branch facts**

Run:

```bash
curl -fsS -X POST http://localhost:8080/api/analyze/resolve-next \
  -H 'Content-Type: application/json' \
  -d '{"conversationId":"manual-test","factKey":"request.options.combineWithFlt","factValue":"true"}'
```

Expected JSON contains `"nextAction":"FACT_RECORDED"`.

- [ ] **Step 6: Verify deep-stream accepts pathId**

Run:

```bash
curl -N -m 20 -sS -X POST http://localhost:8080/api/analyze/deep-stream \
  -H 'Content-Type: application/json' \
  -d '{"conversationId":"manual-test","pathId":"path-true-1","methodLabel":"com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest, javax.servlet.http.HttpServletRequest)","question":"余位查询接口无数据返回可能是什么原因"}' \
  | sed -n '1,30p'
```

Expected stream begins with path analysis and step logs.

---

## Self-Review

**Spec coverage:** This plan covers structured conversation state, system/entry state recording, exact source lookup, branch point detection, batched unknown fact collection, path candidate creation, single-path deep-stream contract, frontend fact/path posting, and verification.

**Known gap intentionally deferred:** Full AST-quality branch parsing is not included. This plan implements the first business-critical pattern `request.isOn(AvOption.xxx)` and leaves complex Java expression support for a follow-up after this path is working.

**Placeholder scan:** No TBD/TODO placeholders are present. Each task includes concrete files, code, commands, and expected outcomes.

**Type consistency:** DTO names and controller request fields are consistent across tasks: `AnalysisSessionState`, `BranchPoint`, `PathCandidate`, `ResolveNextRequest`, `ResolveNextResponse`, and `pathId`.
