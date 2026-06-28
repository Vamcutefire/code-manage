package org.example.smartcustomer.controller;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.service.AnalysisConversationService;
import org.example.smartcustomer.service.HybridRagService;
import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.L2VerificationService;
import org.example.smartcustomer.service.L3VerificationService;
import org.example.smartcustomer.service.QuestionRouterService;
import org.example.smartcustomer.service.analysis.AnalysisNextStep;
import org.example.smartcustomer.service.analysis.AnalysisOrchestrator;
import org.example.smartcustomer.service.analysis.AnalysisSessionStore;
import org.example.smartcustomer.service.analysis.FactParsingService;
import org.example.smartcustomer.service.analysis.PathCandidate;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.UnknownFact;
import org.example.smartcustomer.service.analysis.trace.AnalysisExecutionStep;
import org.example.smartcustomer.service.analysis.trace.AnalysisTrace;
import org.example.smartcustomer.service.analysis.trace.AnalysisTraceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 智能对话与验证类 HTTP 入口。
 *
 * 智能对话主链路：
 *  1. /api/analyze/route 只做问题理解，返回结构化 QuestionRoute 和前端状态消息。
 *  2. /api/analyze/entry-points 根据路由结果返回入口候选、清单或待确认参数。
 *  3. /api/analyze/resolve-next 记录用户补充的事实，并判断下一步是否可继续分析。
 *  4. /api/analyze/deep 或 /api/analyze/deep-stream 针对用户选中的入口做深度代码分析。
 *
 * 本 Controller 只负责：
 *  - HTTP 请求/响应 DTO 转换。
 *  - 会话 ID 的创建与延续。
 *  - 调用对应业务服务。
 *
 * 本 Controller 不负责：
 *  - 意图识别、入口匹配、图谱查询、源码读取或 LLM prompt 组装。
 *
 *  - POST /api/hybrid/ask       混合检索问答（向量 + 图谱）
 *  - POST /api/verify/l2        L2 操作语义验证
 *  - POST /api/verify/l3/analyze L3 分析（提取操作 + 识别缺失数据）
 *  - POST /api/verify/l3/verify  L3 验证（用户补充数据后判断）
 */
@Slf4j
@RestController
@RequestMapping("/api")
public class HybridRagController {

    private final HybridRagService hybridRagService;
    private final L2VerificationService l2Service;
    private final L3VerificationService l3Service;
    private final InteractiveAnalysisService interactiveService;
    private final AnalysisConversationService analysisConversationService;
    private final FactParsingService factParsingService;
    private final AnalysisOrchestrator analysisOrchestrator;
    private final AnalysisSessionStore analysisSessionStore;
    private final QuestionRouterService questionRouterService;
    private final AnalysisTraceService analysisTraceService;

    @Autowired
    public HybridRagController(HybridRagService hybridRagService,
                                L2VerificationService l2Service,
                                L3VerificationService l3Service,
                                InteractiveAnalysisService interactiveService,
                                AnalysisConversationService analysisConversationService,
                                FactParsingService factParsingService,
                                AnalysisOrchestrator analysisOrchestrator,
                                AnalysisSessionStore analysisSessionStore,
                                QuestionRouterService questionRouterService,
                                AnalysisTraceService analysisTraceService) {
        this.hybridRagService = hybridRagService;
        this.l2Service = l2Service;
        this.l3Service = l3Service;
        this.interactiveService = interactiveService;
        this.analysisConversationService = analysisConversationService;
        this.factParsingService = factParsingService;
        this.analysisOrchestrator = analysisOrchestrator;
        this.analysisSessionStore = analysisSessionStore;
        this.questionRouterService = questionRouterService;
        this.analysisTraceService = analysisTraceService;
    }

    public HybridRagController(HybridRagService hybridRagService,
                                L2VerificationService l2Service,
                                L3VerificationService l3Service,
                                InteractiveAnalysisService interactiveService,
                                AnalysisConversationService analysisConversationService,
                                FactParsingService factParsingService) {
        AnalysisSessionStore store = new AnalysisSessionStore();
        this.hybridRagService = hybridRagService;
        this.l2Service = l2Service;
        this.l3Service = l3Service;
        this.interactiveService = interactiveService;
        this.analysisConversationService = analysisConversationService;
        this.factParsingService = factParsingService;
        this.analysisSessionStore = store;
        this.analysisOrchestrator = new AnalysisOrchestrator(store);
        this.questionRouterService = null;
        this.analysisTraceService = null;
    }

    public HybridRagController(HybridRagService hybridRagService,
                                L2VerificationService l2Service,
                                L3VerificationService l3Service,
                                InteractiveAnalysisService interactiveService,
                                AnalysisConversationService analysisConversationService,
                                FactParsingService factParsingService,
                                AnalysisOrchestrator analysisOrchestrator,
                                AnalysisSessionStore analysisSessionStore,
                                QuestionRouterService questionRouterService) {
        this(hybridRagService, l2Service, l3Service, interactiveService, analysisConversationService,
            factParsingService, analysisOrchestrator, analysisSessionStore, questionRouterService, null);
    }

    public HybridRagController(HybridRagService hybridRagService,
                                L2VerificationService l2Service,
                                L3VerificationService l3Service,
                                InteractiveAnalysisService interactiveService,
                                AnalysisConversationService analysisConversationService,
                                FactParsingService factParsingService,
                                AnalysisOrchestrator analysisOrchestrator,
                                AnalysisSessionStore analysisSessionStore) {
        this(hybridRagService, l2Service, l3Service, interactiveService, analysisConversationService,
            factParsingService, analysisOrchestrator, analysisSessionStore, null, null);
    }

    public HybridRagController(HybridRagService hybridRagService,
                                L2VerificationService l2Service,
                                L3VerificationService l3Service,
                                InteractiveAnalysisService interactiveService,
                                AnalysisConversationService analysisConversationService) {
        this(hybridRagService, l2Service, l3Service, interactiveService, analysisConversationService,
            new FactParsingService());
    }

    @Data
    public static class AskRequest {
        private String question;
        private int topK = 5;
    }

    @Data
    public static class VerifyRequest {
        private String text;
        private String conversationId;
        private String selectedCapability;
    }

    @Data
    public static class L3VerifyRequest {
        private String text;
        private List<L3VerificationService.UserSupplement> supplements;
    }

    /**
     * 混合检索问答（向量 + 图谱关系）。
     */
    @PostMapping("/hybrid/ask")
    public HybridRagService.HybridAnswer ask(@RequestBody AskRequest req) {
        log.info("混合检索问答: {}", req.getQuestion());
        return hybridRagService.ask(req.getQuestion(), req.getTopK());
    }

    /**
     * L2 操作语义验证。
     */
    @PostMapping("/verify/l2")
    public L2VerificationService.L2Report verifyL2(@RequestBody VerifyRequest req) {
        log.info("L2 语义验证, 文本长度: {}", req.getText() == null ? 0 : req.getText().length());
        return l2Service.verify(req.getText());
    }

    /**
     * L3 分析阶段：提取可执行操作，识别缺失数据。
     * 返回操作列表 + 每个操作需要用户补充的数据清单。
     */
    @PostMapping("/verify/l3/analyze")
    public L3VerificationService.L3Analysis analyzeL3(@RequestBody VerifyRequest req) {
        log.info("L3 分析, 文本长度: {}", req.getText() == null ? 0 : req.getText().length());
        return l3Service.analyze(req.getText());
    }

    /**
     * L3 验证阶段：用户补充缺失数据后，判断操作可执行性。
     * Body: {"text":"原始文字", "supplements":[{"step":1,"dataKey":"表结构","dataValue":"..."}]}
     */
    @PostMapping("/verify/l3/verify")
    public L3VerificationService.L3Report verifyL3(@RequestBody L3VerifyRequest req) {
        log.info("L3 验证, 补充数据: {}", req.getSupplements() == null ? 0 : req.getSupplements().size());
        return l3Service.verify(req.getText(), req.getSupplements() == null
            ? java.util.Collections.emptyList() : req.getSupplements());
    }

    @Data
    public static class AnalyzeRequest {
        private String methodLabel;
        private String question;
        private String conversationId;
        private String pathId;
    }

    @Data
    public static class ResolveNextRequest {
        private String conversationId;
        private String factKey;
        private String factValue;
        private String selectedPathId;
        private Map<String, String> facts;
    }

    @Data
    public static class ResolveNextResponse {
        private String conversationId;
        private String nextAction;
        private String message;
        private String selectedPathId;
        private List<PathCandidate> pathCandidates;
        private List<UnknownFact> missingFacts;
    }

    @Data
    public static class ParseFactsRequest {
        private String material;
        private List<UnknownFact> expectedFacts;
    }

    @Data
    public static class RouteResponse {
        private String conversationId;
        private QuestionRoute route;
        private List<String> statusMessages;
    }

    @PostMapping("/analyze/route")
    public RouteResponse route(@RequestBody VerifyRequest req) {
        log.info("问题路由: {}", req.getText());
        // 路由接口只理解问题，不查询入口、不调用 LLM。前端可用它展示“系统如何理解用户问题”。
        String conversationId = analysisConversationService.recordEntryPointQuestion(
            req.getConversationId(), req.getText());
        beginTrace(conversationId, req.getText());
        try (AnalysisTraceService.TraceScope ignored = openTrace(conversationId)) {
            AnalysisExecutionStep step = startTraceStep("QUESTION_ROUTE", "问题路由", "把自然语言转成结构化任务", "Router");
            QuestionRoute route = questionRouterService.route(req.getText(), req.getSelectedCapability());
            finishTraceStep(step, "success", "识别为 " + route.getTaskType() + "." + route.getTargetType());
            RouteResponse response = new RouteResponse();
            response.setConversationId(conversationId);
            response.setRoute(route);
            response.setStatusMessages(questionRouterService.statusMessages(route));
            return response;
        }
    }

    /**
     * 交互式分析 - Phase 1: 查找入口方法候选列表。
     * 返回与用户问题相关的入口方法（最上层方法），供用户选择。
     */
    @PostMapping("/analyze/entry-points")
    public InteractiveAnalysisService.EntryPointResult findEntryPoints(@RequestBody VerifyRequest req) {
        log.info("查找入口方法: {}", req.getText());
        // 第一阶段会先路由：清单/链路/解释等确定性任务会直接分发；诊断类继续走候选入口流程。
        String conversationId = analysisConversationService.recordEntryPointQuestion(
            req.getConversationId(), req.getText());
        beginTrace(conversationId, req.getText());
        try (AnalysisTraceService.TraceScope ignored = openTrace(conversationId)) {
            AnalysisExecutionStep step = startTraceStep("ENTRY_POINTS", "入口/清单分发", "根据路由结果选择事实源", "Neo4j + intent_dict");
            InteractiveAnalysisService.EntryPointResult result = interactiveService.findEntryPoints(
                req.getText(), req.getSelectedCapability());
            result.setConversationId(conversationId);
            int count = result.getEntryPoints() == null ? 0 : result.getEntryPoints().size();
            String routeText = result.getRoute() == null ? "unknown" : result.getRoute().getTaskType() + "." + result.getRoute().getTargetType();
            finishTraceStep(step, "success", routeText + "，返回 " + count + " 个候选/结果");
            return result;
        }
    }

    /**
     * 交互式分析 - Phase 2: 针对选定的入口方法做深入分析。
     * Body: {"methodLabel":"com.xxx.Class#method(args)", "question":"用户原始问题"}
     */
    @PostMapping("/analyze/deep")
    public InteractiveAnalysisService.AnalysisResult analyzeDeep(@RequestBody AnalyzeRequest req) {
        log.info("深入分析: {} (问题: {})", req.getMethodLabel(), req.getQuestion());
        // 第二阶段要求前端已经选定入口方法；如果 pathId 存在，则优先按用户确认的路径分析。
        String conversationId = analysisConversationService.recordSelectedEntryPoint(
            req.getConversationId(), req.getMethodLabel(), req.getQuestion());
        beginTrace(conversationId, req.getQuestion());
        try (AnalysisTraceService.TraceScope ignored = openTrace(conversationId)) {
            AnalysisExecutionStep step = startTraceStep("DEEP_ANALYSIS", "深度代码分析", req.getMethodLabel(), "Neo4j + code_index + LLM");
            InteractiveAnalysisService.AnalysisResult result = req.getPathId() == null || req.getPathId().isBlank()
                ? interactiveService.analyze(req.getMethodLabel(), req.getQuestion())
                : interactiveService.analyzePath(req.getPathId(), req.getMethodLabel(), req.getQuestion(), msg -> {});
            result.setConversationId(conversationId);
            analysisConversationService.recordAnalysisResult(
                conversationId, req.getMethodLabel(), result.getAnalysis());
            analysisSessionStore.recordAnalysisResult(conversationId, req.getMethodLabel(), req.getQuestion(),
                result.getUnknownFacts(), result.getPathCandidates());
            finishTraceStep(step, "success", "完成深度分析");
            return result;
        }
    }

    @PostMapping("/analyze/resolve-next")
    public ResolveNextResponse resolveNext(@RequestBody ResolveNextRequest req) {
        // 用户提交的入参、配置、日志等事实会统一合并成 facts，再交给编排器判断下一步。
        Map<String, String> facts = new LinkedHashMap<>();
        if (req.getFacts() != null) {
            facts.putAll(req.getFacts());
        }
        if (req.getFactKey() != null && req.getFactValue() != null) {
            facts.put(req.getFactKey(), req.getFactValue());
        }
        String conversationId = analysisConversationService.recordUserFacts(req.getConversationId(), facts);
        try (AnalysisTraceService.TraceScope ignored = openTrace(conversationId)) {
            AnalysisExecutionStep step = startTraceStep("RESOLVE_FACTS", "处理补充数据", "已提交 " + facts.size() + " 个条件", "Conversation State");
            AnalysisNextStep nextStep = analysisOrchestrator.resolveNext(conversationId, facts, req.getSelectedPathId());
            finishTraceStep(step, "success", "下一步: " + nextStep.getNextAction());
            ResolveNextResponse response = new ResolveNextResponse();
            response.setConversationId(conversationId);
            response.setNextAction(nextStep.getNextAction());
            response.setMessage(nextStep.getMessage());
            response.setSelectedPathId(nextStep.getSelectedPathId());
            response.setPathCandidates(nextStep.getPathCandidates());
            response.setMissingFacts(nextStep.getMissingFacts());
            return response;
        }
    }

    @PostMapping("/analyze/parse-facts")
    public FactParsingService.ParseResult parseFacts(@RequestBody ParseFactsRequest req) {
        // 这里只做资料解析：把中文描述、JSON、日志片段等转成可编辑事实，不直接推进分析。
        return factParsingService.parse(req.getMaterial(), req.getExpectedFacts());
    }

    /**
     * 交互式分析 - Phase 2 (SSE 流式): 逐步推送分析过程日志 + 最终结果。
     * 前端通过 EventSource 接收每一步的状态更新。
     */
    @PostMapping(value = "/analyze/deep-stream", produces = org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
    public reactor.core.publisher.Flux<String> analyzeDeepStream(@RequestBody AnalyzeRequest req) {
        log.info("流式深入分析: {} (问题: {})", req.getMethodLabel(), req.getQuestion());
        // 流式接口把分析过程中的步骤消息直接推给前端，最终结果用 [RESULT] 前缀承载 JSON。
        String conversationId = analysisConversationService.recordSelectedEntryPoint(
            req.getConversationId(), req.getMethodLabel(), req.getQuestion());
        beginTrace(conversationId, req.getQuestion());
        return reactor.core.publisher.Flux.create(sink -> {
            new Thread(() -> {
                try (AnalysisTraceService.TraceScope ignored = openTrace(conversationId)) {
                    AnalysisExecutionStep step = startTraceStep("DEEP_STREAM", "流式深度分析", req.getMethodLabel(), "Neo4j + code_index + LLM");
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
                    result.setConversationId(conversationId);
                    analysisConversationService.recordAnalysisResult(
                        conversationId, req.getMethodLabel(), result.getAnalysis());
                    analysisSessionStore.recordAnalysisResult(conversationId, req.getMethodLabel(), req.getQuestion(),
                        result.getUnknownFacts(), result.getPathCandidates());
                    // 最终结果作为 JSON 推送
                    String json = new com.fasterxml.jackson.databind.ObjectMapper()
                        .writeValueAsString(result);
                    sink.next("[RESULT]" + json);
                    finishTraceStep(step, "success", "完成流式深度分析");
                    sink.complete();
                } catch (Exception e) {
                    sink.next("[ERROR]" + e.getMessage());
                    sink.complete();
                }
            }).start();
        });
    }

    @GetMapping("/analyze/trace/{conversationId}")
    public AnalysisTrace trace(@PathVariable String conversationId) {
        if (analysisTraceService == null) {
            AnalysisTrace empty = new AnalysisTrace();
            empty.setConversationId(conversationId);
            return empty;
        }
        return analysisTraceService.getTrace(conversationId);
    }

    private void beginTrace(String conversationId, String question) {
        if (analysisTraceService != null) {
            analysisTraceService.begin(conversationId, question);
        }
    }

    private AnalysisTraceService.TraceScope openTrace(String conversationId) {
        if (analysisTraceService == null) {
            return null;
        }
        return analysisTraceService.open(conversationId);
    }

    private AnalysisExecutionStep startTraceStep(String stage, String title, String detail, String dataSource) {
        return analysisTraceService == null ? null : analysisTraceService.startStep(stage, title, detail, dataSource);
    }

    private void finishTraceStep(AnalysisExecutionStep step, String status, String detail) {
        if (analysisTraceService != null) {
            analysisTraceService.finishStep(step, status, detail);
        }
    }
}
