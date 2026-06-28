package org.example.smartcustomer.service;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.client.QdrantVectorClient;
import org.example.smartcustomer.service.analysis.AnalysisSessionState;
import org.example.smartcustomer.service.analysis.BranchPoint;
import org.example.smartcustomer.service.analysis.BranchPointDetector;
import org.example.smartcustomer.service.analysis.DtoFieldResolver;
import org.example.smartcustomer.service.analysis.PathCandidate;
import org.example.smartcustomer.service.analysis.PathCandidateService;
import org.example.smartcustomer.service.analysis.PromptTemplateService;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.SourceResolver;
import org.example.smartcustomer.service.analysis.UnknownFact;
import org.example.smartcustomer.service.analysis.UnknownFactCollector;
import org.example.smartcustomer.service.analysis.entrypoint.EntryPointCandidateService;
import org.example.smartcustomer.service.analysis.trace.AnalysisTraceService;
import org.neo4j.driver.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 交互式代码分析服务。
 *
 * Phase 1 - findEntryPoints: 根据用户问题，找到相关入口方法
 *   查询链路（优先级从高到低）：
 *     1. 意图词典匹配（MySQL intent_dict）→ 直接拿到 entryPoints
 *     2. 语义文档向量检索（Qdrant semantic_documents）→ 从命中文档提取 nodeId
 *     3. Endpoint 关键词搜索（Neo4j）→ 补充
 *     4. 调用链反向追溯 → 找到入口方法
 *
 * Phase 2 - analyze: 用户选定入口方法后，深入分析
 *   - 从语义文档获取方法描述
 *   - 从图谱获取调用链（callees）
 *   - LLM 聚焦分析
 */
@Slf4j
@Service
public class InteractiveAnalysisService {

    private final DashScopeClient dashScopeClient;
    private final CodeRagService codeRagService;
    private final KnowledgeGraphQueryService kgQueryService;
    private final KnowledgeManagementService kmService;
    private final QdrantVectorClient qdrantClient;
    private final Driver neo4jDriver;
    private final org.example.smartcustomer.config.CodeIndexConfig codeIndexConfig;
    private final BranchPointDetector branchPointDetector = new BranchPointDetector();
    private final UnknownFactCollector unknownFactCollector;
    private final SourceResolver sourceResolver;
    private final PromptTemplateService promptTemplateService;
    private final PathCandidateService pathCandidateService = new PathCandidateService();
    private final QuestionRouterService questionRouterService;
    private final AnalysisTaskDispatcher analysisTaskDispatcher;
    private final EntryPointCandidateService entryPointCandidateService;
    private final AnalysisTraceService analysisTraceService;
    private Map<String, String> javadocCache;  // methodLabel → javadoc
    private Map<String, String> sourceSnippetCache;  // methodLabel → sourceSnippet

    @Autowired
    public InteractiveAnalysisService(DashScopeClient dashScopeClient,
                                       CodeRagService codeRagService,
                                       KnowledgeGraphQueryService kgQueryService,
                                       KnowledgeManagementService kmService,
                                       QdrantVectorClient qdrantClient,
                                       Driver neo4jDriver,
                                       org.example.smartcustomer.config.CodeIndexConfig codeIndexConfig,
                                       QuestionRouterService questionRouterService,
                                       AnalysisTaskDispatcher analysisTaskDispatcher,
                                       EntryPointCandidateService entryPointCandidateService,
                                       AnalysisTraceService analysisTraceService) {
        this.dashScopeClient = dashScopeClient;
        this.codeRagService = codeRagService;
        this.kgQueryService = kgQueryService;
        this.kmService = kmService;
        this.qdrantClient = qdrantClient;
        this.neo4jDriver = neo4jDriver;
        this.codeIndexConfig = codeIndexConfig;
        this.unknownFactCollector = new UnknownFactCollector(new DtoFieldResolver(codeIndexConfig));
        this.sourceResolver = new SourceResolver(codeIndexConfig);
        this.promptTemplateService = new PromptTemplateService();
        this.questionRouterService = questionRouterService;
        this.analysisTaskDispatcher = analysisTaskDispatcher;
        this.entryPointCandidateService = entryPointCandidateService;
        this.analysisTraceService = analysisTraceService;
    }

    /** 从 intent_seed.json 加载 methodLabel → javadoc 映射 */
    private Map<String, String> getJavadocCache() {
        if (javadocCache != null) return javadocCache;
        javadocCache = new HashMap<>();
        try {
            java.io.File file = new java.io.File(codeIndexConfig.getCodeIndexPath()
                .replace("code_index.json", "intent_seed.json"));
            if (!file.exists()) return javadocCache;
            com.fasterxml.jackson.databind.JsonNode root =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(file);
            for (com.fasterxml.jackson.databind.JsonNode entry : root.path("entries")) {
                String methodLabel = entry.path("methodLabel").asText("");
                String javadoc = entry.path("javadoc").asText("");
                if (!methodLabel.isEmpty() && !javadoc.isEmpty()
                    && !javadoc.contains("待人工确认")) {
                    javadocCache.put(methodLabel, javadoc.trim());
                }
            }
            log.info("加载 intent_seed javadoc: {} 条", javadocCache.size());
        } catch (Exception e) {
            log.warn("加载 intent_seed 失败: {}", e.getMessage());
        }
        return javadocCache;
    }

    // ==================== Phase 1: 找入口方法 ====================

    /**
     * 第一阶段：根据用户自然语言找到下一步可操作对象。
     *
     * 所有能力统一由 AnalysisTaskDispatcher 分发到对应 CapabilityChain：
     *  - inventory → 全量/业务域端点盘点
     *  - incident_diagnosis → 多数据源候选入口搜索
     *  - code_understanding / impact_analysis / requirement_assessment / knowledge_management
     */
    public EntryPointResult findEntryPoints(String question) {
        return findEntryPoints(question, null);
    }

    public EntryPointResult findEntryPoints(String question, String selectedCapability) {
        long startTime = System.currentTimeMillis();
        log.info("查找入口方法: {}", question);

        QuestionRoute route = questionRouterService.route(question, selectedCapability);
        recordTrace("QUESTION_ROUTE", "问题理解", route.getTaskType() + "." + route.getTargetType(), "Router");

        EntryPointResult result = analysisTaskDispatcher.dispatch(question, route);
        int count = result.getEntryPoints() == null ? 0 : result.getEntryPoints().size();
        recordTrace("TASK_DISPATCH", "任务分发", "返回 " + count + " 个结果", route.getCapability());
        result.setRoute(route);
        result.setStatusMessages(questionRouterService.statusMessages(route));
        log.info("入口查找完成: {} 个结果, 总耗时: {}ms", count, System.currentTimeMillis() - startTime);
        return result;
    }

    /**
     * 通过 Endpoint label（如 "GET /query/realTime"）反查 handler methodLabel。
     * 用于前端误传 endpoint label 而非 methodLabel 的情况。
     */
    private String resolveMethodLabelFromEndpoint(String endpointLabel) {
        try {
            List<Map<String, Object>> endpoints = kgQueryService.findEndpoints(endpointLabel, 5);
            for (Map<String, Object> ep : endpoints) {
                String endpoint = String.valueOf(ep.get("endpoint"));
                String handler = String.valueOf(ep.get("handler"));
                if (endpoint != null && endpoint.equals(endpointLabel) && handler != null && handler.contains("#")) {
                    return handler;
                }
            }
            // 如果精确匹配失败，尝试模糊匹配
            for (Map<String, Object> ep : endpoints) {
                String handler = String.valueOf(ep.get("handler"));
                if (handler != null && handler.contains("#")) {
                    return handler;
                }
            }
        } catch (Exception e) {
            log.warn("通过 Endpoint label 反查 handler 失败: {}", e.getMessage());
        }
        return null;
    }

    // ==================== Phase 2: 深入分析 ====================

    /**
     * 针对选定的入口方法做深入分析（流式，逐步推送步骤日志）。
     *
     * 流程:
     *   Step 4: 获取完整调用链（Neo4j，递归到叶子，不截断）
     *   Step 5: 获取关联关系（Neo4j，表/配置/Redis/外部调用）
     *   Step 6: 获取关键代码片段（Qdrant payload，不重新 embedding）
     *   Step 7: 构建 LLM 提示词 + LLM 分析（含追问机制）
     *
     * @param stepCallback 每完成一步，回调推送日志给前端
     */
    public AnalysisResult analyze(String methodLabel, String question, java.util.function.Consumer<String> stepCallback) {
        return analyzeInternal(null, methodLabel, question, stepCallback, false);
    }

    public AnalysisResult analyzePath(String pathId, String methodLabel, String question,
                                      java.util.function.Consumer<String> stepCallback) {
        return analyzeInternal(pathId, methodLabel, question, stepCallback, true);
    }

    private AnalysisResult analyzeInternal(String pathId, String methodLabel, String question,
                                           java.util.function.Consumer<String> stepCallback,
                                           boolean forceLlm) {
        log.info("深入分析: {} (问题: {})", methodLabel, question);

        // 如果 methodLabel 不含 #（可能是 Endpoint label 如 "GET /query/realTime"），
        // 先通过 Endpoint label 反查 handler methodLabel
        if (methodLabel != null && !methodLabel.contains("#")) {
            String resolved = resolveMethodLabelFromEndpoint(methodLabel);
            if (resolved != null) {
                log.info("入口解析: {} → {}", methodLabel, resolved);
                methodLabel = resolved;
            } else {
                log.warn("入口解析失败: {} 不是合法的方法标签，也无法从 Endpoint 反查", methodLabel);
            }
        }

        AnalysisResult result = new AnalysisResult();
        result.setMethodLabel(methodLabel);
        result.setQuestion(question);
        result.setPathId(pathId);

        // Step 4: 获取完整调用链
        stepCallback.accept("🔗 正在获取完整调用链...");
        CallChainTree chainTree = getFullCallChain(methodLabel);
        result.setCallChain(chainTree.getNodes());
        stepCallback.accept(String.format("✅ 调用链: %d 个方法, 最大深度 %d", chainTree.getTotalMethods(), chainTree.getMaxDepth()));
        recordTrace("CALL_CHAIN", "读取完整调用链",
            String.format("%d 个方法，最大深度 %d", chainTree.getTotalMethods(), chainTree.getMaxDepth()), "Neo4j CALLS");
        log.info("调用链: {} 个方法, 最大深度 {}", chainTree.getTotalMethods(), chainTree.getMaxDepth());

        // Step 5: 获取关联关系
        stepCallback.accept("🔗 正在获取关联关系（表/配置/Redis/外部调用）...");
        RelationInfo relations = getRelations(methodLabel, chainTree);
        result.setRelations(relations);
        stepCallback.accept(String.format("✅ 关联: %d 表, %d 配置, %d Redis, %d 外部调用",
            relations.getTables().size(), relations.getConfigs().size(),
            relations.getRedisOps().size(), relations.getExternalApis().size()));
        recordTrace("RELATIONS", "读取关联关系",
            String.format("%d 表, %d 配置, %d Redis, %d 外部调用",
                relations.getTables().size(), relations.getConfigs().size(),
                relations.getRedisOps().size(), relations.getExternalApis().size()),
            "Neo4j");
        log.info("关联关系: {} 表, {} 配置, {} Redis, {} 外部调用",
            relations.getTables().size(), relations.getConfigs().size(),
            relations.getRedisOps().size(), relations.getExternalApis().size());

        // Step 6: 获取关键代码片段
        stepCallback.accept("📄 正在获取关键代码片段...");
        List<CodeSnippet> keySnippets = getKeyCodeSnippets(methodLabel, chainTree);
        result.setAnalysisTrace(buildTrace("SNIPPETS_READY", methodLabel, keySnippets, null));
        stepCallback.accept(String.format("✅ 获取 %d 个关键代码片段", keySnippets.size()));
        recordTrace("CODE_SNIPPETS", "读取关键代码片段", "获取 " + keySnippets.size() + " 个片段", "code_index + Qdrant payload");
        log.info("关键代码片段: {} 个", keySnippets.size());

        stepCallback.accept("🧭 正在识别分支条件和未知数据...");
        List<BranchPoint> branchPoints = detectBranchPoints(methodLabel, keySnippets);
        List<UnknownFact> unknownFacts = unknownFactCollector.collect(branchPoints, methodLabel);
        AnalysisSessionState state = new AnalysisSessionState();
        state.setQuestion(question);
        state.setSelectedEntryPoint(methodLabel);
        state.setBranchPoints(branchPoints);
        state.setUnknownFacts(unknownFacts);
        state.setPathCandidates(pathCandidateService.buildCandidates(state));
        result.setBranchPoints(branchPoints);
        result.setUnknownFacts(unknownFacts);
        result.setPathCandidates(state.getPathCandidates());
        result.setAnalysisTrace(buildTrace("FACTS_REQUIRED", methodLabel, keySnippets, state.getPathCandidates()));
        stepCallback.accept(String.format("✅ 发现 %d 个分支点, %d 个待确认数据",
            branchPoints.size(), unknownFacts.size()));
        recordTrace("BRANCH_FACTS", "识别分支与未知数据",
            String.format("%d 个分支点，%d 个待确认数据", branchPoints.size(), unknownFacts.size()),
            "BranchPointDetector");

        if (!forceLlm && !unknownFacts.isEmpty()) {
            result.setAnalysis(buildUnknownFactsMessage(unknownFacts, state.getPathCandidates()));
            stepCallback.accept("📝 已生成待确认数据清单，等待用户补充后再进入路径分析");
            return result;
        }

        // Step 7: LLM 分析
        if (pathId != null && !pathId.isBlank()) {
            stepCallback.accept("🧭 正在分析已选择路径: " + pathId);
        }
        stepCallback.accept("🧠 正在分析，请稍候...");
        String analysis = analyzeWithLLM(question, methodLabel, chainTree, relations, keySnippets, stepCallback);
        result.setAnalysis(analysis);
        result.setAnalysisTrace(buildTrace("ANSWERED", methodLabel, keySnippets, state.getPathCandidates()));
        stepCallback.accept("✅ 分析完成");
        recordTrace("ANSWER", "生成分析结论", "已生成对话结论", "LLM + deterministic context");

        return result;
    }

    /** 兼容旧接口（无步骤回调） */
    public AnalysisResult analyze(String methodLabel, String question) {
        return analyze(methodLabel, question, msg -> {});
    }

    private List<BranchPoint> detectBranchPoints(String methodLabel, List<CodeSnippet> snippets) {
        List<BranchPoint> points = new ArrayList<>();
        String exactSource = getFullCodeIndexSource(methodLabel);
        if (exactSource != null) {
            points.addAll(branchPointDetector.detect(methodLabel, exactSource));
        }
        for (CodeSnippet snippet : snippets) {
            points.addAll(branchPointDetector.detect(snippet.getMethodLabel(), snippet.getCode()));
        }
        return points.stream()
            .collect(Collectors.collectingAndThen(
                Collectors.toMap(
                    BranchPoint::getRequiredFactKey,
                    point -> point,
                    (left, right) -> left,
                    LinkedHashMap::new),
                map -> new ArrayList<>(map.values())));
    }

    private void recordTrace(String stage, String title, String detail, String dataSource) {
        if (analysisTraceService != null) {
            analysisTraceService.recordStep(stage, title, detail, dataSource);
        }
    }

    private String getFullCodeIndexSource(String methodLabel) {
        String source = getSourceSnippetCache().get(methodLabel);
        if (source == null && !methodLabel.contains("(")) {
            source = findSnippetByPrefix(methodLabel);
        }
        if (source != null && !source.isBlank() && !source.endsWith("...")) {
            return source;
        }
        String fileSource = sourceResolver.resolveMethodSource(methodLabel);
        if (fileSource != null && !fileSource.isBlank()) {
            return fileSource;
        }
        return source == null || source.isBlank() ? null : source;
    }

    private String readMethodSourceFromCodeIndex(String methodLabel) {
        try {
            String path = codeIndexConfig.getCodeIndexPath();
            if (path == null || path.isBlank()) return null;
            java.io.File indexFile = new java.io.File(path);
            if (!indexFile.exists()) return null;
            com.fasterxml.jackson.databind.JsonNode root =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(indexFile);
            String projectBasePath = root.path("projectBasePath").asText(indexFile.getParent());
            SourceLocation location = findSourceLocation(root, methodLabel);
            if (location == null || location.file == null || location.startLine <= 0 || location.endLine < location.startLine) {
                return null;
            }
            java.nio.file.Path sourcePath = java.nio.file.Path.of(location.file);
            if (!sourcePath.isAbsolute()) {
                sourcePath = java.nio.file.Path.of(projectBasePath).resolve(location.file);
            }
            if (!java.nio.file.Files.exists(sourcePath)) {
                return null;
            }
            List<String> lines = java.nio.file.Files.readAllLines(sourcePath);
            int start = Math.max(0, location.startLine - 1);
            int end = Math.min(lines.size(), location.endLine);
            if (start >= end) return null;
            return String.join("\n", lines.subList(start, end));
        } catch (Exception e) {
            log.warn("按源码行号读取方法失败 {}: {}", methodLabel, e.getMessage());
            return null;
        }
    }

    private SourceLocation findSourceLocation(com.fasterxml.jackson.databind.JsonNode node, String methodLabel) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        if (node.isObject()) {
            String label = node.path("methodLabel").asText("");
            if (label.isEmpty()) label = node.path("label").asText("");
            if (label.isEmpty()) label = node.path("id").asText("");
            if (methodLabel.equals(label)) {
                SourceLocation location = new SourceLocation();
                location.file = node.path("file").asText(null);
                location.startLine = node.path("startLine").asInt(-1);
                location.endLine = node.path("endLine").asInt(-1);
                return location;
            }
            java.util.Iterator<com.fasterxml.jackson.databind.JsonNode> children = node.elements();
            while (children.hasNext()) {
                SourceLocation found = findSourceLocation(children.next(), methodLabel);
                if (found != null) return found;
            }
        } else if (node.isArray()) {
            for (com.fasterxml.jackson.databind.JsonNode child : node) {
                SourceLocation found = findSourceLocation(child, methodLabel);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static class SourceLocation {
        private String file;
        private int startLine;
        private int endLine;
    }

    private String buildUnknownFactsMessage(List<UnknownFact> facts, List<PathCandidate> paths) {
        StringBuilder sb = new StringBuilder();
        sb.append("先不进入 LLM 路径分析。当前入口存在会影响结论的数据，请能提供多少就补充多少：\n\n");
        for (int i = 0; i < facts.size(); i++) {
            UnknownFact fact = facts.get(i);
            sb.append(i + 1).append(". ").append(fact.getLabel()).append("\n");
            sb.append("   key: ").append(fact.getFactKey()).append("\n");
            sb.append("   影响: ").append(fact.getReason()).append("\n");
            sb.append("   示例: ").append(fact.getExample()).append("\n\n");
        }
        if (paths != null && !paths.isEmpty()) {
            sb.append("如果暂时无法提供这些数据，系统会保留以下候选路径，每次只选择一条给 LLM 分析：\n");
            for (PathCandidate path : paths) {
                sb.append("- ").append(path.getPathId()).append(": ").append(path.getLabel());
                if (path.getAssumption() != null) {
                    sb.append(" (假设: ").append(path.getAssumption()).append(")");
                }
                sb.append("\n");
            }
        }
        return sb.toString();
    }

    // ---------- Step 4: 完整调用链 ----------

    /**
     * 递归获取完整调用链（callees），直到叶子节点。
     * 不截断，全部从 Neo4j 查询（无需 embedding）。
     */
    private CallChainTree getFullCallChain(String methodLabel) {
        CallChainTree tree = new CallChainTree();
        Set<String> visited = new HashSet<>();  // 防环
        CallChainNode root = buildCallChainNode(methodLabel, 0, visited, tree);
        tree.setRoot(root);
        return tree;
    }

    /** 递归构建调用链节点 */
    private CallChainNode buildCallChainNode(String methodLabel, int depth, Set<String> visited, CallChainTree tree) {
        CallChainNode node = new CallChainNode();
        node.setMethodLabel(methodLabel);
        node.setDepth(depth);

        // 防环
        if (visited.contains(methodLabel)) {
            node.setChildren(new ArrayList<>());
            return node;
        }
        visited.add(methodLabel);
        tree.incrementTotal();

        // 更新最大深度
        if (depth > tree.getMaxDepth()) {
            tree.setMaxDepth(depth);
        }

        // 查 callees
        List<CallChainNode> children = new ArrayList<>();
        try {
            List<Map<String, Object>> callees = kgQueryService.findCallees(methodLabel, 20);
            for (Map<String, Object> c : callees) {
                String calleeLabel = (String) c.get("callee");
                if (calleeLabel != null && !calleeLabel.isEmpty()) {
                    CallChainNode child = buildCallChainNode(calleeLabel, depth + 1, visited, tree);
                    child.setLine(c.get("line") != null ? String.valueOf(c.get("line")) : "");
                    children.add(child);
                }
            }
        } catch (Exception e) {
            log.warn("查 callees 失败 {}: {}", methodLabel, e.getMessage());
        }
        node.setChildren(children);
        return node;
    }

    // ---------- Step 5: 关联关系 ----------

    /**
     * 从 Neo4j 获取入口方法及其调用链涉及的关联关系。
     * 包括: 数据库表、配置项、Redis操作、外部API调用。
     */
    private RelationInfo getRelations(String methodLabel, CallChainTree chainTree) {
        RelationInfo info = new RelationInfo();
        Set<String> allMethods = chainTree.getAllMethodLabels();

        try (Session session = neo4jDriver.session()) {
            // 涉及的表
            Result tableRes = session.run(
                "MATCH (m:Method)-[:USES_TABLE]->(t:Table) " +
                "WHERE m.label IN $methods " +
                "RETURN DISTINCT t.label AS table", Map.of("methods", new ArrayList<>(allMethods)));
            while (tableRes.hasNext()) {
                info.getTables().add(tableRes.next().get("table").asString());
            }

            // 涉及的配置项
            Result configRes = session.run(
                "MATCH (m:Method)-[:READS_CONFIG]->(c:ConfigKey) " +
                "WHERE m.label IN $methods " +
                "RETURN DISTINCT c.label AS config", Map.of("methods", new ArrayList<>(allMethods)));
            while (configRes.hasNext()) {
                info.getConfigs().add(configRes.next().get("config").asString());
            }

            // 涉及的 Redis 操作
            Result redisRes = session.run(
                "MATCH (m:Method)-[:USES_REDIS]->(r:RedisOperation) " +
                "WHERE m.label IN $methods " +
                "RETURN DISTINCT r.label AS redis", Map.of("methods", new ArrayList<>(allMethods)));
            while (redisRes.hasNext()) {
                info.getRedisOps().add(redisRes.next().get("redis").asString());
            }

            // 涉及的外部 API 调用
            Result extRes = session.run(
                "MATCH (m:Method)-[:CALLS_EXTERNAL]->(e:ExternalApi) " +
                "WHERE m.label IN $methods " +
                "RETURN DISTINCT e.label AS ext", Map.of("methods", new ArrayList<>(allMethods)));
            while (extRes.hasNext()) {
                info.getExternalApis().add(extRes.next().get("ext").asString());
            }
        } catch (Exception e) {
            log.warn("查关联关系失败: {}", e.getMessage());
        }
        return info;
    }

    // ---------- Step 6: 关键代码片段 ----------

    /**
     * 获取关联最强的代码片段。
     *
     * 选择策略（后续可优化）:
     *   1. 入口方法本身（必选）
     *   2. 分叉节点：被调用链中多个方法调用的方法
     *   3. 有 riskSignals 的节点（uses-database/calls-external-api 等）
     *   4. 叶子节点（实际执行逻辑的地方）
     *
     * 代码从 Qdrant payload 的 searchText 获取（不重新 embedding）。
     */
    private List<CodeSnippet> getKeyCodeSnippets(String entryMethod, CallChainTree chainTree) {
        List<CodeSnippet> snippets = new ArrayList<>();

        // 收集所有方法，统计被调用次数（分叉度）
        Map<String, Integer> callCount = new HashMap<>();
        for (String method : chainTree.getAllMethodLabels()) {
            callCount.put(method, 0);
        }
        countCalls(chainTree.getRoot(), callCount);

        // 筛选关键方法
        Set<String> keyMethods = new LinkedHashSet<>();
        keyMethods.add(entryMethod);  // 入口方法
        Set<String> priorityBusinessMethods = collectPriorityBusinessMethods(chainTree);
        keyMethods.addAll(priorityBusinessMethods);

        // 分叉节点（被调用 >= 2 次）
        for (Map.Entry<String, Integer> e : callCount.entrySet()) {
            if (e.getValue() >= 2) keyMethods.add(e.getKey());
        }

        // 叶子节点（无 children）
        for (CallChainNode node : chainTree.getNodes()) {
            if (node.getChildren() == null || node.getChildren().isEmpty()) {
                keyMethods.add(node.getMethodLabel());
            }
        }

        // 限制总数（避免上下文过长）
        if (keyMethods.size() > 10) {
            List<String> sorted = new ArrayList<>(keyMethods);
            // 入口方法排第一，近端业务方法优先，其余按分叉度排序
            sorted.sort((a, b) -> {
                if (a.equals(entryMethod)) return -1;
                if (b.equals(entryMethod)) return 1;
                int scoreA = methodPriorityScore(a, priorityBusinessMethods, callCount);
                int scoreB = methodPriorityScore(b, priorityBusinessMethods, callCount);
                return scoreB - scoreA;
            });
            keyMethods = new LinkedHashSet<>(sorted.subList(0, 10));
        }

        // 从 Qdrant payload 获取代码（不重新 embedding，用 1 次 embedding 检索）
        try {
            // 用入口方法的 embedding 做一次检索，从结果中匹配 keyMethods
            String shortName = shortenMethod(entryMethod);
            List<Float> queryVec = dashScopeClient.embed(shortName);
            List<SemanticDocIngestService.SemanticDoc> docs = qdrantClient.searchSemanticDocs(queryVec, 20);

            // 按 methodLabel 匹配
            for (String method : keyMethods) {
                for (SemanticDocIngestService.SemanticDoc doc : docs) {
                    if (doc.getNodeId() != null && doc.getNodeId().contains(method)) {
                        CodeSnippet snippet = new CodeSnippet();
                        snippet.setMethodLabel(method);
                        snippet.setShortName(shortenMethod(method));
                        String text = doc.getSearchText();
                        if (text != null && text.length() > 800) text = text.substring(0, 800) + "...";
                        snippet.setCode(text);
                        snippet.setRiskSignals(doc.getRiskSignals());
                        snippets.add(snippet);
                        break;
                    }
                }
            }
        } catch (Exception e) {
            log.warn("获取代码片段失败: {}", e.getMessage());
        }

        Set<String> existing = snippets.stream()
            .map(CodeSnippet::getMethodLabel)
            .collect(Collectors.toCollection(LinkedHashSet::new));
        for (String method : keyMethods) {
            if (existing.contains(method)) continue;
            CodeSnippet snippet = getCodeIndexSnippet(method);
            if (snippet != null) {
                snippets.add(snippet);
                existing.add(method);
            }
        }

        return snippets;
    }

    private Set<String> collectPriorityBusinessMethods(CallChainTree chainTree) {
        Set<String> methods = new LinkedHashSet<>();
        for (CallChainNode node : chainTree.getNodes()) {
            String label = node.getMethodLabel();
            if (node.getDepth() <= 2 && isBusinessServiceMethod(label)) {
                methods.add(label);
            }
        }
        return methods;
    }

    private boolean isBusinessServiceMethod(String methodLabel) {
        if (methodLabel == null || !methodLabel.contains("#")) return false;
        String className = methodLabel.substring(0, methodLabel.indexOf('#'));
        String methodName = methodLabel.substring(methodLabel.indexOf('#') + 1);
        int paren = methodName.indexOf('(');
        if (paren > 0) methodName = methodName.substring(0, paren);
        if (methodName.startsWith("get") || methodName.startsWith("set") || methodName.startsWith("is")) {
            return false;
        }
        return className.endsWith("Service")
            || className.endsWith("Facade")
            || className.contains(".service.")
            || className.contains(".web.api.");
    }

    private int methodPriorityScore(String methodLabel, Set<String> priorityBusinessMethods,
                                    Map<String, Integer> callCount) {
        int score = callCount.getOrDefault(methodLabel, 0) * 10;
        if (priorityBusinessMethods.contains(methodLabel)) {
            score += 1000;
        }
        if (isBusinessServiceMethod(methodLabel)) {
            score += 100;
        }
        return score;
    }

    private CodeSnippet getCodeIndexSnippet(String methodLabel) {
        String source = sourceResolver.resolveMethodSource(methodLabel);
        if (source == null || source.isBlank()) {
            source = getSourceSnippetCache().get(methodLabel);
            // 前缀匹配：如果精确匹配失败，尝试用不含参数的 methodLabel 匹配
            if (source == null && !methodLabel.contains("(")) {
                source = findSnippetByPrefix(methodLabel);
            }
        }
        if (source == null || source.isBlank()) {
            return null;
        }
        CodeSnippet snippet = new CodeSnippet();
        snippet.setMethodLabel(methodLabel);
        snippet.setShortName(shortenMethod(methodLabel));
        if (source.length() > 800) source = source.substring(0, 800) + "...";
        snippet.setCode(source);
        snippet.setRiskSignals(Collections.emptyList());
        return snippet;
    }

    private Map<String, String> getSourceSnippetCache() {
        if (sourceSnippetCache != null) return sourceSnippetCache;
        sourceSnippetCache = new HashMap<>();
        try {
            String path = codeIndexConfig.getCodeIndexPath();
            if (path == null || path.isBlank()) return sourceSnippetCache;
            java.io.File file = new java.io.File(path);
            if (!file.exists()) return sourceSnippetCache;
            com.fasterxml.jackson.databind.JsonNode root =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(file);
            collectSourceSnippets(root, sourceSnippetCache);
            log.info("加载 code_index sourceSnippet: {} 条", sourceSnippetCache.size());
        } catch (Exception e) {
            log.warn("加载 code_index sourceSnippet 失败: {}", e.getMessage());
        }
        return sourceSnippetCache;
    }

    private void collectSourceSnippets(com.fasterxml.jackson.databind.JsonNode node, Map<String, String> snippets) {
        if (node == null || node.isMissingNode() || node.isNull()) return;
        if (node.isObject()) {
            String methodLabel = node.path("methodLabel").asText("");
            if (methodLabel.isEmpty()) {
                methodLabel = node.path("label").asText("");
            }
            if (methodLabel.isEmpty()) {
                methodLabel = node.path("id").asText("");
            }
            String sourceSnippet = node.path("sourceSnippet").asText("");
            if (!methodLabel.isEmpty() && !sourceSnippet.isEmpty()) {
                snippets.putIfAbsent(methodLabel, sourceSnippet);
                // 同时存一个不含参数的短名 key，方便前缀匹配
                int parenIdx = methodLabel.indexOf('(');
                if (parenIdx > 0) {
                    String shortKey = methodLabel.substring(0, parenIdx);
                    snippets.putIfAbsent(shortKey, sourceSnippet);
                }
            }
            node.fields().forEachRemaining(entry -> collectSourceSnippets(entry.getValue(), snippets));
        } else if (node.isArray()) {
            for (com.fasterxml.jackson.databind.JsonNode child : node) {
                collectSourceSnippets(child, snippets);
            }
        }
    }

    /** 按前缀查找代码片段（methodLabel 不含参数时，匹配含参数的 key） */
    private String findSnippetByPrefix(String methodLabel) {
        Map<String, String> cache = getSourceSnippetCache();
        // 先精确查短名 key（collectSourceSnippets 已存了短名 key）
        String source = cache.get(methodLabel);
        if (source != null) return source;
        // 遍历找前缀匹配
        String prefix = methodLabel + "(";
        for (Map.Entry<String, String> entry : cache.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** 统计调用链中每个方法被调用的次数 */
    private void countCalls(CallChainNode node, Map<String, Integer> callCount) {
        if (node.getChildren() != null) {
            for (CallChainNode child : node.getChildren()) {
                callCount.merge(child.getMethodLabel(), 1, Integer::sum);
                countCalls(child, callCount);
            }
        }
    }

    // ---------- Step 7: LLM 分析（含追问机制） ----------

    /**
     * LLM 分析，支持追问。
     *
     * 第一轮: 给 LLM 调用链 + 关系 + 关键代码片段
     * 如果 LLM 回复中包含"需要查看"某方法，自动获取该方法代码，再问一轮
     * 最多追问 2 轮，避免无限循环
     */
    private String analyzeWithLLM(String question, String methodLabel,
                                   CallChainTree chainTree, RelationInfo relations,
                                   List<CodeSnippet> keySnippets) {
        return analyzeWithLLM(question, methodLabel, chainTree, relations, keySnippets, msg -> {});
    }

    private String analyzeWithLLM(String question, String methodLabel,
                                   CallChainTree chainTree, RelationInfo relations,
                                   List<CodeSnippet> keySnippets,
                                   java.util.function.Consumer<String> streamCallback) {
        // 构建第一轮提示词
        String prompt = buildAnalysisPrompt(question, methodLabel, chainTree, relations, keySnippets);
        String systemPrompt = promptTemplateService.render("deep-analysis", "system", Map.of());
        String userPrompt = promptTemplateService.render("deep-analysis", "user",
            Map.of("question", question, "analysis_context", prompt));
        log.info("LLM prompt 长度: {} 字符", userPrompt.length());
        // 用流式调用收集结果（避免长文本分析导致 WebClient 超时）
        String analysis;
        try {
            analysis = dashScopeClient.chatStream(systemPrompt, userPrompt)
                .doOnNext(chunk -> streamCallback.accept("[TOKEN]" + chunk))
                .collect(java.util.stream.Collectors.joining())
                .block();
        } catch (Exception e) {
            log.error("流式 LLM 调用失败，尝试同步调用: {}", e.getMessage());
            analysis = dashScopeClient.chat(systemPrompt, userPrompt);
        }
        if (analysis == null || analysis.isEmpty()) {
            analysis = "LLM 未返回内容，请重试。";
        }

        // 检查 LLM 是否需要更多代码
        int maxFollowUps = 2;
        for (int i = 0; i < maxFollowUps; i++) {
            String neededMethod = extractMethodRequest(analysis);
            if (neededMethod == null) break;

            log.info("LLM 追问: 需要查看 {}", neededMethod);
            // 获取该方法代码
            CodeSnippet extra = fetchSnippetByMethodLabel(neededMethod);
            if (extra == null) {
                analysis += "\n\n[系统] 未找到方法 " + neededMethod + " 的代码。";
                break;
            }
            // 追加到提示词，再问一轮（流式）
            String followUpPrompt = buildFollowUpPrompt(question, analysis, extra);
            String followUpSystem = promptTemplateService.render("deep-analysis-followup", "system", Map.of());
            String followUpUser = promptTemplateService.render("deep-analysis-followup", "user",
                Map.of(
                    "question", question,
                    "previous_analysis", analysis,
                    "method_short", extra.getShortName(),
                    "code", extra.getCode()
                ));
            try {
                String followUpResult = dashScopeClient.chatStream(followUpSystem, followUpUser.isBlank() ? followUpPrompt : followUpUser)
                    .collect(java.util.stream.Collectors.joining())
                    .block();
                if (followUpResult != null && !followUpResult.isEmpty()) {
                    analysis = followUpResult;
                }
            } catch (Exception e) {
                log.warn("追问流式调用失败: {}", e.getMessage());
            }
        }

        return analysis;
    }

    /** 检测 LLM 回复中是否要求查看更多方法 */
    private String extractMethodRequest(String llmResponse) {
        if (llmResponse == null) return null;
        java.util.regex.Matcher needMore = java.util.regex.Pattern
            .compile("<need_more>\\s*([^<]+?)\\s*</need_more>")
            .matcher(llmResponse);
        if (needMore.find()) {
            return needMore.group(1).trim();
        }
        String lower = llmResponse.toLowerCase();
        if (!lower.contains("需要查看") && !lower.contains("需要看")
            && !lower.contains("need to see") && !lower.contains("需要更多")) {
            return null;
        }
        // 提取方法名（简单匹配 # 格式）
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
            "([A-Za-z_][\\w.]*#[A-Za-z_]\\w*\\([^)]*\\))").matcher(llmResponse);
        if (m.find()) return m.group(1);
        return null;
    }

    /** 按 methodLabel 从 Qdrant 获取代码片段 */
    private CodeSnippet fetchSnippetByMethodLabel(String methodLabel) {
        // 1. 先从 code_index 源文件读取（支持前缀匹配）
        String source = sourceResolver.resolveMethodSource(methodLabel);
        if (source != null && !source.isBlank()) {
            CodeSnippet snippet = new CodeSnippet();
            snippet.setMethodLabel(methodLabel);
            snippet.setShortName(shortenMethod(methodLabel));
            snippet.setCode(source);
            snippet.setRiskSignals(Collections.emptyList());
            return snippet;
        }
        // 2. 从 sourceSnippet 缓存读取（支持前缀匹配）
        if (!methodLabel.contains("(")) {
            source = findSnippetByPrefix(methodLabel);
            if (source != null && !source.isBlank()) {
                CodeSnippet snippet = new CodeSnippet();
                snippet.setMethodLabel(methodLabel);
                snippet.setShortName(shortenMethod(methodLabel));
                snippet.setCode(source);
                snippet.setRiskSignals(Collections.emptyList());
                return snippet;
            }
        }
        // 3. Qdrant 语义搜索 fallback
        try {
            List<Float> vec = dashScopeClient.embed(shortenMethod(methodLabel));
            List<SemanticDocIngestService.SemanticDoc> docs = qdrantClient.searchSemanticDocs(vec, 10);
            for (SemanticDocIngestService.SemanticDoc doc : docs) {
                if (doc.getNodeId() != null && matchesMethodLabel(doc.getNodeId(), methodLabel)) {
                    CodeSnippet snippet = new CodeSnippet();
                    snippet.setMethodLabel(methodLabel);
                    snippet.setShortName(shortenMethod(methodLabel));
                    String text = doc.getSearchText();
                    if (text != null && text.length() > 800) text = text.substring(0, 800) + "...";
                    snippet.setCode(text);
                    return snippet;
                }
            }
        } catch (Exception e) {
            log.warn("获取追问代码失败: {}", e.getMessage());
        }
        return null;
    }

    /** methodLabel 匹配：支持精确匹配和前缀匹配（不含参数 → 含参数） */
    private boolean matchesMethodLabel(String nodeId, String methodLabel) {
        if (nodeId.contains(methodLabel)) return true;
        // methodLabel 不含参数时，nodeId 可能以 methodLabel + "(" 开头
        if (!methodLabel.contains("(") && nodeId.contains(methodLabel + "(")) return true;
        return false;
    }

    private Map<String, Object> buildTrace(String stage, String methodLabel, List<CodeSnippet> snippets,
                                           List<PathCandidate> pathCandidates) {
        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("stage", stage);
        trace.put("selectedEntryPoint", methodLabel);
        trace.put("methodsSentToLlm", snippets == null ? List.of() : snippets.stream()
            .map(CodeSnippet::getMethodLabel)
            .collect(Collectors.toList()));
        trace.put("pathCandidates", pathCandidates == null ? List.of() : pathCandidates);
        trace.put("llmContextIncluded", false);
        return trace;
    }

    // ---------- 提示词构建 ----------

    /**
     * 构建分析提示词。
     * 包含: 用户问题 + 入口接口 + 完整调用链 + 关联关系 + 关键代码片段
     */
    private String buildAnalysisPrompt(String question, String methodLabel,
                                        CallChainTree chainTree, RelationInfo relations,
                                        List<CodeSnippet> keySnippets) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是资深代码分析专家。请根据以下信息深入分析用户的问题。\n\n");

        // 用户问题
        sb.append("【用户问题】\n").append(question).append("\n\n");

        // 入口接口
        String javadoc = getJavadocCache().get(methodLabel);
        sb.append("【入口接口】\n");
        sb.append(shortenMethod(methodLabel)).append("\n");
        if (javadoc != null) sb.append("业务描述: ").append(javadoc).append("\n");
        sb.append("\n");

        // 完整调用链（树形结构，紧凑）
        sb.append("【完整调用链】\n");
        sb.append(formatCallTree(chainTree.getRoot(), "", true)).append("\n\n");

        // 关联关系（带缺失数据标注）
        if (!relations.getTables().isEmpty() || !relations.getConfigs().isEmpty()
            || !relations.getRedisOps().isEmpty() || !relations.getExternalApis().isEmpty()) {
            sb.append("【关联关系】（标注了缺失数据，需要用户补充）\n");
            if (!relations.getTables().isEmpty()) {
                sb.append("数据库表:\n");
                for (String t : relations.getTables()) {
                    sb.append("  - 表名: ").append(t).append(" | 值: 缺失（需要用户提供表结构和数据）\n");
                }
            }
            if (!relations.getConfigs().isEmpty()) {
                sb.append("配置项:\n");
                for (String c : relations.getConfigs()) {
                    sb.append("  - 配置名: ").append(c).append(" | 值: 缺失（需要用户提供当前配置值）\n");
                }
            }
            if (!relations.getRedisOps().isEmpty()) {
                sb.append("Redis操作:\n");
                for (String r : relations.getRedisOps()) {
                    sb.append("  - 操作: ").append(r).append(" | 值: 缺失（需要用户提供Redis实际数据）\n");
                }
            }
            if (!relations.getExternalApis().isEmpty()) {
                sb.append("外部调用:\n");
                for (String e : relations.getExternalApis()) {
                    sb.append("  - 接口: ").append(e).append(" | 值: 缺失（需要用户提供接口返回值）\n");
                }
            }
            sb.append("\n");
        }

        // 关键代码片段
        if (!keySnippets.isEmpty()) {
            sb.append("【关键代码片段】\n");
            for (CodeSnippet s : keySnippets) {
                sb.append("--- ").append(s.getShortName()).append(" ---\n");
                if (s.getRiskSignals() != null && !s.getRiskSignals().isEmpty()) {
                    sb.append("风险信号: ").append(String.join(", ", s.getRiskSignals())).append("\n");
                }
                String code = s.getCode();
                if (code != null && code.length() > 600) code = code.substring(0, 600) + "...";
                sb.append(code).append("\n\n");
            }
        }

        // 分析要求
        sb.append("【分析要求】\n");
        sb.append("1. 从代码层面分析问题，定位到具体方法/行号\n");
        sb.append("2. 沿调用链逐层分析，指出关键逻辑、条件判断、异常处理\n");
        sb.append("3. 对于缺失的数据（配置值、数据库数据、Redis数据、入参等）：\n");
        sb.append("   - 不要猜测或编造，明确标注为「需要补充」\n");
        sb.append("   - 列出缺失数据清单，格式: 名称 | 当前状态: 缺失\n");
        sb.append("   - 说明每个缺失数据对分析的影响\n");
        sb.append("4. 如果当前代码片段不足以定位问题，请明确说明需要查看哪个方法的代码\n");
        sb.append("5. 自我审查：分析完成后，对照调用链和代码验证你的结论是否合理\n");
        sb.append("   - 如果结论基于假设，标注「假设」并说明依据\n");
        sb.append("   - 如果结论与代码矛盾，重新分析\n");
        sb.append("6. 如果建议执行操作（SQL/命令/配置修改），标注操作的具体步骤和风险\n");
        sb.append("7. 回答用中文，结构清晰\n");
        sb.append("8. 回答末尾附上「缺失数据清单」和「建议补充信息」\n");

        return sb.toString();
    }

    /** 构建追问提示词 */
    private String buildFollowUpPrompt(String question, String previousAnalysis, CodeSnippet extraCode) {
        StringBuilder sb = new StringBuilder();
        sb.append("用户问题: ").append(question).append("\n\n");
        sb.append("你之前的分析:\n").append(previousAnalysis).append("\n\n");
        sb.append("你要求查看的方法代码:\n");
        sb.append("--- ").append(extraCode.getShortName()).append(" ---\n");
        sb.append(extraCode.getCode()).append("\n\n");
        sb.append("请结合这个方法的代码，给出最终分析结论。");
        return sb.toString();
    }

    /** 格式化调用树为文本（缩进树形，用短方法名控制长度） */
    private String formatCallTree(CallChainNode node, String prefix, boolean isLast) {
        StringBuilder sb = new StringBuilder();
        sb.append(prefix).append(isLast ? "└─ " : "├─ ")
          .append(node.getShortLabel());  // 短名: ClassName.method()
        if (node.getLine() != null && !node.getLine().isEmpty()) {
            sb.append(" (行:").append(node.getLine()).append(")");
        }
        sb.append("\n");

        List<CallChainNode> children = node.getChildren();
        if (children != null) {
            for (int i = 0; i < children.size(); i++) {
                String childPrefix = prefix + (isLast ? "   " : "│  ");
                sb.append(formatCallTree(children.get(i), childPrefix, i == children.size() - 1));
                // 控制总长度，超过 3000 字符截断
                if (sb.length() > 3000) {
                    sb.append("...（调用链过长，已截断展示，完整调用链见下方列表）\n");
                    return sb.toString();
                }
            }
        }
        return sb.toString();
    }

    // ---------- 数据结构 ----------

    private String shortenMethod(String full) {
        if (full == null) return "";
        int idx = full.lastIndexOf('.');
        if (idx > 0 && idx < full.length() - 1) {
            String pkg = full.substring(0, idx);
            String cls = pkg.substring(pkg.lastIndexOf('.') + 1);
            String rest = full.substring(idx + 1);
            return cls + "." + rest;
        }
        return full;
    }

    // ==================== 数据结构 ====================

    @Data
    public static class EntryPoint {
        private String methodLabel;     // 完整方法标签
        private String entryPointType;  // HTTP接口 / 入口方法 / 方法
        private String endpoint;        // 如 "GET /query"
        private String title;           // 业务描述（如 "余位查询"）
        private String filePath;
        private int hops;               // 距离匹配方法的跳数
        private List<String> callChain; // 从入口到匹配方法的调用链
        private String source;          // 来源
        private String matchedMethod;   // 匹配到的方法

        /** 前端显示用：ClassName.methodName() */
        public String getShortLabel() {
            if (methodLabel == null) return "";
            int hashIdx = methodLabel.indexOf('#');
            if (hashIdx < 0) return methodLabel;
            String classPart = methodLabel.substring(0, hashIdx);
            String methodPart = methodLabel.substring(hashIdx + 1);
            // 提取简单类名
            String shortClass = classPart.substring(classPart.lastIndexOf('.') + 1);
            // 提取方法名（不含参数）
            String shortMethod = methodPart.contains("(") ? methodPart.substring(0, methodPart.indexOf('(')) : methodPart;
            return shortClass + "." + shortMethod + "()";
        }
    }

    @Data
    public static class EntryPointResult {
        private String question;
        private String conversationId;
        private QuestionRoute route;
        private List<String> statusMessages = new ArrayList<>();
        private List<EntryPoint> entryPoints;
        private List<UnknownFact> sharedUnknownFacts = new ArrayList<>();
        private String summary;
    }

    @Data
    public static class CallChainNode {
        private String methodLabel;
        private String line;
        private int depth;
        private List<CallChainNode> children;

        public String getShortLabel() {
            if (methodLabel == null) return "";
            int hashIdx = methodLabel.indexOf('#');
            if (hashIdx < 0) return methodLabel;
            String classPart = methodLabel.substring(0, hashIdx);
            String methodPart = methodLabel.substring(hashIdx + 1);
            String shortClass = classPart.substring(classPart.lastIndexOf('.') + 1);
            String shortMethod = methodPart.contains("(") ? methodPart.substring(0, methodPart.indexOf('(')) : methodPart;
            return shortClass + "." + shortMethod + "()";
        }
    }

    /** 完整调用链树 */
    @Data
    public static class CallChainTree {
        private CallChainNode root;
        private int totalMethods = 0;
        private int maxDepth = 0;
        private List<CallChainNode> nodes = new ArrayList<>();

        public void incrementTotal() { totalMethods++; }

        /** 获取调用链中所有方法的 label 集合 */
        public Set<String> getAllMethodLabels() {
            Set<String> labels = new LinkedHashSet<>();
            collectLabels(root, labels);
            return labels;
        }

        /** 扁平化获取所有节点 */
        public List<CallChainNode> getNodes() {
            if (nodes.isEmpty() && root != null) {
                collectNodes(root, nodes);
            }
            return nodes;
        }

        private void collectLabels(CallChainNode node, Set<String> labels) {
            if (node == null) return;
            labels.add(node.getMethodLabel());
            if (node.getChildren() != null) {
                for (CallChainNode child : node.getChildren()) {
                    collectLabels(child, labels);
                }
            }
        }

        private void collectNodes(CallChainNode node, List<CallChainNode> list) {
            if (node == null) return;
            list.add(node);
            if (node.getChildren() != null) {
                for (CallChainNode child : node.getChildren()) {
                    collectNodes(child, list);
                }
            }
        }
    }

    /** 关联关系信息 */
    @Data
    public static class RelationInfo {
        private List<String> tables = new ArrayList<>();
        private List<String> configs = new ArrayList<>();
        private List<String> redisOps = new ArrayList<>();
        private List<String> externalApis = new ArrayList<>();
    }

    /** 代码片段 */
    @Data
    public static class CodeSnippet {
        private String methodLabel;
        private String shortName;
        private String code;
        private List<String> riskSignals;
    }

    @Data
    public static class AnalysisResult {
        private String methodLabel;
        private String question;
        private String conversationId;
        private String pathId;
        private List<CallChainNode> callChain;
        private RelationInfo relations;
        private List<BranchPoint> branchPoints = new ArrayList<>();
        private List<UnknownFact> unknownFacts = new ArrayList<>();
        private List<PathCandidate> pathCandidates = new ArrayList<>();
        private Map<String, Object> analysisTrace = new LinkedHashMap<>();
        private String analysis;
    }
}
