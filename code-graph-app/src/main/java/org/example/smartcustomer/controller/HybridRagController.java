package org.example.smartcustomer.controller;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.service.AnalysisConversationService;
import org.example.smartcustomer.service.InteractiveAnalysisService;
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
 * 智能对话 HTTP 入口。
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
 */
@Slf4j
@RestController
@RequestMapping("/api")
public class HybridRagController {

    private final InteractiveAnalysisService interactiveService;
    private final AnalysisConversationService analysisConversationService;
    private final FactParsingService factParsingService;
    private final AnalysisOrchestrator analysisOrchestrator;
    private final AnalysisSessionStore analysisSessionStore;
    private final QuestionRouterService questionRouterService;
    private final AnalysisTraceService analysisTraceService;

    @Autowired
    public HybridRagController(InteractiveAnalysisService interactiveService,
                                AnalysisConversationService analysisConversationService,
                                FactParsingService factParsingService,
                                AnalysisOrchestrator analysisOrchestrator,
                                AnalysisSessionStore analysisSessionStore,
                                QuestionRouterService questionRouterService,
                                AnalysisTraceService analysisTraceService) {
        this.interactiveService = interactiveService;
        this.analysisConversationService = analysisConversationService;
        this.factParsingService = factParsingService;
        this.analysisOrchestrator = analysisOrchestrator;
        this.analysisSessionStore = analysisSessionStore;
        this.questionRouterService = questionRouterService;
        this.analysisTraceService = analysisTraceService;
    }

    @Data
    public static class VerifyRequest {
        private String text;
        private String conversationId;
        private String selectedCapability;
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

    @PostMapping("/analyze/entry-points")
    public InteractiveAnalysisService.EntryPointResult findEntryPoints(@RequestBody VerifyRequest req) {
        log.info("查找入口方法: {}", req.getText());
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

    @PostMapping("/analyze/deep")
    public InteractiveAnalysisService.AnalysisResult analyzeDeep(@RequestBody AnalyzeRequest req) {
        log.info("深入分析: {} (问题: {})", req.getMethodLabel(), req.getQuestion());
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
        return factParsingService.parse(req.getMaterial(), req.getExpectedFacts());
    }

    @PostMapping(value = "/analyze/deep-stream", produces = org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
    public reactor.core.publisher.Flux<String> analyzeDeepStream(@RequestBody AnalyzeRequest req) {
        log.info("流式深入分析: {} (问题: {})", req.getMethodLabel(), req.getQuestion());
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
        return analysisTraceService.getTrace(conversationId);
    }

    private void beginTrace(String conversationId, String question) {
        analysisTraceService.begin(conversationId, question);
    }

    private AnalysisTraceService.TraceScope openTrace(String conversationId) {
        return analysisTraceService.open(conversationId);
    }

    private AnalysisExecutionStep startTraceStep(String stage, String title, String detail, String dataSource) {
        return analysisTraceService.startStep(stage, title, detail, dataSource);
    }

    private void finishTraceStep(AnalysisExecutionStep step, String status, String detail) {
        analysisTraceService.finishStep(step, status, detail);
    }
}
