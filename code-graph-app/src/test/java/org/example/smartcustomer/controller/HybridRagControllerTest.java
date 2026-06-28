package org.example.smartcustomer.controller;

import org.example.smartcustomer.service.AnalysisConversationService;
import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.QuestionRouterService;
import org.example.smartcustomer.service.analysis.AnalysisOrchestrator;
import org.example.smartcustomer.service.analysis.AnalysisSessionStore;
import org.example.smartcustomer.service.analysis.FactParsingService;
import org.example.smartcustomer.service.analysis.PathCandidate;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.UnknownFact;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class HybridRagControllerTest {

    @Test
    void routeEndpointReturnsRouteAndStatusMessages() {
        InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
        AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
        QuestionRouterService routerService = mock(QuestionRouterService.class);
        HybridRagController controller = new HybridRagController(null, null, null, interactiveService,
            conversationService, new FactParsingService(), null, null, routerService);
        when(conversationService.recordEntryPointQuestion(null, "系统有哪些API端点")).thenReturn("conv-1");
        QuestionRoute route = new QuestionRoute();
        route.setTaskType("inventory");
        route.setTargetType("endpoint");
        route.setScope("all");
        route.setNextAction("return_inventory");
        route.setConfidence(0.92);
        route.setReasons(List.of("命中 API + 有哪些，判断为接口盘点"));
        when(routerService.route("系统有哪些API端点")).thenReturn(route);
        when(routerService.statusMessages(route)).thenReturn(List.of(
            "状态：理解问题",
            "已识别问题类型：接口盘点",
            "目标对象：Endpoint",
            "查询范围：当前系统全部 API",
            "数据源：Neo4j Endpoint"
        ));

        HybridRagController.VerifyRequest request = new HybridRagController.VerifyRequest();
        request.setText("系统有哪些API端点");

        HybridRagController.RouteResponse response = controller.route(request);

        assertEquals("conv-1", response.getConversationId());
        assertEquals("inventory", response.getRoute().getTaskType());
        assertTrue(response.getStatusMessages().contains("已识别问题类型：接口盘点"));
        assertTrue(response.getStatusMessages().contains("数据源：Neo4j Endpoint"));
    }

    @Test
    void entryPointSearchRecordsConversationButPassesOnlyQuestionToAnalyzer() {
        InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
        AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
        HybridRagController controller = new HybridRagController(null, null, null, interactiveService, conversationService);

        InteractiveAnalysisService.EntryPointResult result = new InteractiveAnalysisService.EntryPointResult();
        result.setQuestion("查余位");
        result.setEntryPoints(Collections.emptyList());
        result.setSharedUnknownFacts(List.of(new UnknownFact()));
        when(interactiveService.findEntryPoints("查余位")).thenReturn(result);
        when(conversationService.recordEntryPointQuestion(null, "查余位")).thenReturn("conv-1");

        HybridRagController.VerifyRequest request = new HybridRagController.VerifyRequest();
        request.setText("查余位");

        InteractiveAnalysisService.EntryPointResult response = controller.findEntryPoints(request);

        assertEquals("conv-1", response.getConversationId());
        assertEquals(1, response.getSharedUnknownFacts().size());
        verify(interactiveService).findEntryPoints("查余位");
        verifyNoMoreInteractions(interactiveService);
    }

    @Test
    void deepAnalysisRecordsSelectionButPassesOnlyQuestionAndMethodToAnalyzer() {
        InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
        AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
        HybridRagController controller = new HybridRagController(null, null, null, interactiveService, conversationService);

        InteractiveAnalysisService.AnalysisResult result = new InteractiveAnalysisService.AnalysisResult();
        result.setMethodLabel("com.example.Api#query()");
        result.setQuestion("查余位");
        result.setAnalysis("分析结果");
        when(conversationService.recordSelectedEntryPoint("conv-1", "com.example.Api#query()", "查余位"))
            .thenReturn("conv-1");
        when(interactiveService.analyze("com.example.Api#query()", "查余位")).thenReturn(result);

        HybridRagController.AnalyzeRequest request = new HybridRagController.AnalyzeRequest();
        request.setConversationId("conv-1");
        request.setMethodLabel("com.example.Api#query()");
        request.setQuestion("查余位");

        InteractiveAnalysisService.AnalysisResult response = controller.analyzeDeep(request);

        assertEquals("conv-1", response.getConversationId());
        verify(interactiveService).analyze("com.example.Api#query()", "查余位");
        verify(conversationService).recordAnalysisResult("conv-1", "com.example.Api#query()", "分析结果");
        verifyNoMoreInteractions(interactiveService);
    }

    @Test
    void deepStreamEmitsPlainSsePayloadsForSpringToFrame() {
        InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
        AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
        HybridRagController controller = new HybridRagController(null, null, null, interactiveService, conversationService);

        InteractiveAnalysisService.AnalysisResult result = new InteractiveAnalysisService.AnalysisResult();
        result.setMethodLabel("com.example.Api#query()");
        result.setQuestion("查余位");
        result.setAnalysis("分析结果");
        when(conversationService.recordSelectedEntryPoint("conv-1", "com.example.Api#query()", "查余位"))
            .thenReturn("conv-1");
        when(interactiveService.analyze(eq("com.example.Api#query()"), eq("查余位"), any()))
            .thenAnswer(invocation -> {
                Consumer<String> callback = invocation.getArgument(2);
                callback.accept("正在分析");
                return result;
            });

        HybridRagController.AnalyzeRequest request = new HybridRagController.AnalyzeRequest();
        request.setConversationId("conv-1");
        request.setMethodLabel("com.example.Api#query()");
        request.setQuestion("查余位");

        List<String> events = controller.analyzeDeepStream(request)
            .collectList()
            .block(Duration.ofSeconds(1));

        assertEquals("正在分析", events.get(0));
        assertFalse(events.get(0).startsWith("data:"));
        assertTrue(events.get(1).startsWith("[RESULT]"));
        verify(conversationService).recordAnalysisResult("conv-1", "com.example.Api#query()", "分析结果");
    }

    @Test
    void resolveNextRecordsUserFactsAndReturnsPathOptions() {
        InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
        AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
        HybridRagController controller = new HybridRagController(null, null, null, interactiveService, conversationService);

        Map<String, String> facts = new LinkedHashMap<>();
        facts.put("request.options.combineWithFlt", "true");
        facts.put("request.systemId", "123");
        when(conversationService.recordUserFacts("conv-1", facts)).thenReturn("conv-1");

        HybridRagController.ResolveNextRequest request = new HybridRagController.ResolveNextRequest();
        request.setConversationId("conv-1");
        request.setFacts(facts);

        HybridRagController.ResolveNextResponse response = controller.resolveNext(request);

        assertEquals("conv-1", response.getConversationId());
        assertEquals("LLM_ANALYZE", response.getNextAction());
        verify(conversationService).recordUserFacts("conv-1", facts);
        verifyNoInteractions(interactiveService);
    }

    @Test
    void resolveNextReturnsSelectedPathWhenFactsMatchStoredCandidates() {
        InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
        AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
        AnalysisSessionStore sessionStore = new AnalysisSessionStore();
        AnalysisOrchestrator orchestrator = new AnalysisOrchestrator(sessionStore);
        HybridRagController controller = new HybridRagController(null, null, null, interactiveService,
            conversationService, new FactParsingService(), orchestrator, sessionStore);

        PathCandidate truePath = new PathCandidate();
        truePath.setPathId("path-combine-true");
        truePath.setLabel("组合航班路径");
        truePath.setAssumption("request.options.combineWithFlt=true");
        PathCandidate falsePath = new PathCandidate();
        falsePath.setPathId("path-combine-false");
        falsePath.setLabel("普通余位路径");
        falsePath.setAssumption("request.options.combineWithFlt=false");
        sessionStore.recordAnalysisResult("conv-1", "com.example.Api#query()", "查余位",
            List.of(), List.of(truePath, falsePath));

        Map<String, String> facts = new LinkedHashMap<>();
        facts.put("request.options.combineWithFlt", "是");
        when(conversationService.recordUserFacts("conv-1", facts)).thenReturn("conv-1");

        HybridRagController.ResolveNextRequest request = new HybridRagController.ResolveNextRequest();
        request.setConversationId("conv-1");
        request.setFacts(facts);

        HybridRagController.ResolveNextResponse response = controller.resolveNext(request);

        assertEquals("PATH_SELECTED", response.getNextAction());
        assertEquals("path-combine-true", response.getSelectedPathId());
        assertEquals(2, response.getPathCandidates().size());
        verify(conversationService).recordUserFacts("conv-1", facts);
    }

    @Test
    void resolveNextDoesNotBlockOnMissingFactsAfterUserSubmitsPartialFacts() {
        InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
        AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
        AnalysisSessionStore sessionStore = new AnalysisSessionStore();
        AnalysisOrchestrator orchestrator = new AnalysisOrchestrator(sessionStore);
        HybridRagController controller = new HybridRagController(null, null, null, interactiveService,
            conversationService, new FactParsingService(), orchestrator, sessionStore);

        UnknownFact flightNo = new UnknownFact();
        flightNo.setFactKey("request.flightNo");
        UnknownFact departureDate = new UnknownFact();
        departureDate.setFactKey("request.departureDate");
        PathCandidate defaultPath = new PathCandidate();
        defaultPath.setPathId("path-default");
        defaultPath.setLabel("默认路径");
        sessionStore.recordAnalysisResult("conv-1", "com.example.Api#queryRealTime()", "查实时余位",
            List.of(flightNo, departureDate), List.of(defaultPath));

        Map<String, String> facts = new LinkedHashMap<>();
        facts.put("request.flightNo", "MU5101");
        when(conversationService.recordUserFacts("conv-1", facts)).thenReturn("conv-1");

        HybridRagController.ResolveNextRequest request = new HybridRagController.ResolveNextRequest();
        request.setConversationId("conv-1");
        request.setFacts(facts);

        HybridRagController.ResolveNextResponse response = controller.resolveNext(request);

        assertEquals("PATH_SELECTED", response.getNextAction());
        assertEquals("path-default", response.getSelectedPathId());
        assertEquals(1, response.getPathCandidates().size());
        verify(conversationService).recordUserFacts("conv-1", facts);
    }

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

        assertTrue(events.get(0).startsWith("[RESULT]"));
        verify(interactiveService).analyzePath(eq("path-1"), eq("com.example.Api#query()"), eq("查余位"), any());
    }

    @Test
    void parseFactsReturnsEditableParsedFactsFromMaterial() {
        InteractiveAnalysisService interactiveService = mock(InteractiveAnalysisService.class);
        AnalysisConversationService conversationService = mock(AnalysisConversationService.class);
        FactParsingService factParsingService = mock(FactParsingService.class);
        HybridRagController controller = new HybridRagController(null, null, null, interactiveService, conversationService, factParsingService);

        UnknownFact expected = new UnknownFact();
        expected.setFactKey("request.systemId");
        expected.setLabel("请求 systemId");
        HybridRagController.ParseFactsRequest request = new HybridRagController.ParseFactsRequest();
        request.setMaterial("systemId=123");
        request.setExpectedFacts(List.of(expected));

        FactParsingService.ParseResult parsed = new FactParsingService.ParseResult();
        FactParsingService.ParsedFact parsedFact = new FactParsingService.ParsedFact();
        parsedFact.setFactKey("request.systemId");
        parsedFact.setDisplayName("请求 systemId");
        parsedFact.setValue("123");
        parsedFact.setEditable(true);
        parsed.getParsedFacts().add(parsedFact);
        when(factParsingService.parse("systemId=123", List.of(expected))).thenReturn(parsed);

        FactParsingService.ParseResult response = controller.parseFacts(request);

        assertEquals("request.systemId", response.getParsedFacts().get(0).getFactKey());
        assertTrue(response.getParsedFacts().get(0).isEditable());
        verify(factParsingService).parse("systemId=123", List.of(expected));
    }
}
