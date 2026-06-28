package org.example.smartcustomer.service;

import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.entity.IntentDict;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AnalysisTaskDispatcherTest {

    @Test
    void endpointInventoryReturnsAllEndpointRowsWithoutHandlerDeduping() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        when(kgService.findEndpoints("", 200)).thenReturn(List.of(
            Map.of(
                "endpoint", "GET /query",
                "handler", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)",
                "handlerType", "Method"),
            Map.of(
                "endpoint", "GET /av/query",
                "handler", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)",
                "handlerType", "Method")
        ));
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(kgService, kmService);

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch(
            "系统有哪些API端点",
            route("inventory", "endpoint", "all", "return_inventory"));

        assertEquals(2, result.getEntryPoints().size());
        assertTrue(result.getEntryPoints().stream().anyMatch(e -> "GET /query".equals(e.getEndpoint())));
        assertTrue(result.getEntryPoints().stream().anyMatch(e -> "GET /av/query".equals(e.getEndpoint())));
        assertEquals("找到 2 个 API 端点", result.getSummary());
        verifyNoInteractions(kmService);
    }

    @Test
    void businessDomainEndpointInventorySearchesByBusinessTerm() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        when(kgService.findEndpoints("余位查询", 200)).thenReturn(List.of(
            Map.of(
                "endpoint", "GET /query",
                "handler", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)",
                "handlerType", "Method")
        ));
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(kgService, mock(KnowledgeManagementService.class));
        QuestionRoute route = route("inventory", "endpoint", "business_domain", "return_inventory");
        route.setTargetHints(List.of("余位查询"));
        route.setBusinessTerms(List.of("余位查询"));

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch(
            "找到查询余位相关的所有接口",
            route);

        assertEquals(1, result.getEntryPoints().size());
        assertEquals("GET /query", result.getEntryPoints().get(0).getEndpoint());
        verify(kgService).findEndpoints("余位查询", 200);
    }

    @Test
    void businessDomainEndpointInventoryFallsBackAcrossBusinessTerms() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        when(kgService.findEndpoints("实时余位查询", 200)).thenReturn(List.of());
        when(kgService.findEndpoints("余位查询", 200)).thenReturn(List.of(
            Map.of(
                "endpoint", "GET /query",
                "handler", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)",
                "handlerType", "Method")
        ));
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(kgService, mock(KnowledgeManagementService.class));
        QuestionRoute route = route("inventory", "endpoint", "business_domain", "return_inventory");
        route.setBusinessTerms(List.of("实时余位查询", "余位查询"));
        route.setTargetHints(List.of("实时余位查询", "余位查询"));

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch(
            "找到实时余位查询相关的所有接口",
            route);

        assertEquals(1, result.getEntryPoints().size());
        assertEquals("GET /query", result.getEntryPoints().get(0).getEndpoint());
        verify(kgService).findEndpoints("实时余位查询", 200);
        verify(kgService).findEndpoints("余位查询", 200);
    }

    @Test
    void businessDomainEndpointInventoryUsesIntentDictionaryEntryPointsWhenGraphKeywordMisses() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        when(kgService.findEndpoints("余位查询", 200)).thenReturn(List.of());
        IntentDict intent = new IntentDict();
        intent.setIntent("余位查询");
        intent.setEntryPoints("[{\"methodLabel\":\"com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)\",\"endpoint\":\"GET /query\"}]");
        when(kmService.matchIntents("ats-avd", "找到查询余位相关的所有接口")).thenReturn(List.of(intent));
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(kgService, kmService);
        QuestionRoute route = route("inventory", "endpoint", "business_domain", "return_inventory");
        route.setBusinessTerms(List.of("余位查询"));
        route.setTargetHints(List.of("余位查询"));

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch(
            "找到查询余位相关的所有接口",
            route);

        assertEquals(1, result.getEntryPoints().size());
        assertEquals("GET /query", result.getEntryPoints().get(0).getEndpoint());
        assertTrue(result.getEntryPoints().get(0).getMethodLabel().contains("AvApi#query"));
    }

    @Test
    void businessDomainEndpointInventoryMatchesIntentDictionaryByBusinessTermFragment() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        when(kgService.findEndpoints("余位", 200)).thenReturn(List.of());
        IntentDict intent = new IntentDict();
        intent.setIntent("余位查询,实时接口");
        intent.setSynonyms("余位查询,座位查询,舱位查询");
        intent.setEntryPoints("[{\"methodLabel\":\"com.tuniu.avd.web.api.AvApi#queryRealTime(com.tuniu.avd.intf.dto.av.RealAvRequest)\",\"endpoint\":\"GET /av/query/realTime\"}]");
        when(kmService.matchIntents("ats-avd", "找到查询余位相关的所有接口")).thenReturn(List.of());
        when(kmService.matchIntents("ats-avd", "余位")).thenReturn(List.of(intent));
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(kgService, kmService);
        QuestionRoute route = route("inventory", "endpoint", "business_domain", "return_inventory");
        route.setBusinessTerms(List.of("余位"));
        route.setTargetHints(List.of("余位"));

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch(
            "找到查询余位相关的所有接口",
            route);

        assertEquals(1, result.getEntryPoints().size());
        assertEquals("GET /av/query/realTime", result.getEntryPoints().get(0).getEndpoint());
    }

    @Test
    void businessDomainEndpointInventorySkipsIntentEntriesWithoutEndpoint() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        when(kgService.findEndpoints("余位", 200)).thenReturn(List.of());
        IntentDict intent = new IntentDict();
        intent.setIntent("余位查询");
        intent.setSynonyms("余位查询");
        intent.setEntryPoints("["
            + "{\"methodLabel\":\"com.tuniu.avd.service.StockService#getAvail()\",\"endpoint\":null},"
            + "{\"methodLabel\":\"com.tuniu.avd.web.api.AvApi#queryRealTime()\",\"endpoint\":\"GET /av/query/realTime\"}"
            + "]");
        when(kmService.matchIntents("ats-avd", "找到查询余位相关的所有接口")).thenReturn(List.of());
        when(kmService.matchIntents("ats-avd", "余位")).thenReturn(List.of(intent));
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(kgService, kmService);
        QuestionRoute route = route("inventory", "endpoint", "business_domain", "return_inventory");
        route.setBusinessTerms(List.of("余位"));
        route.setTargetHints(List.of("余位"));

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch(
            "找到查询余位相关的所有接口",
            route);

        assertEquals(1, result.getEntryPoints().size());
        assertEquals("GET /av/query/realTime", result.getEntryPoints().get(0).getEndpoint());
    }

    @Test
    void clarificationRouteReturnsQuestionsInsteadOfInventory() {
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class));
        QuestionRoute route = route("lookup", "unknown", "system", "ask_clarification");
        route.setMode("clarification");
        route.setNeedsClarification(true);
        route.setClarificationQuestions(List.of("请补充要分析的接口、方法或业务域。"));

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch("这个怎么回事", route);

        assertEquals(0, result.getEntryPoints().size());
        assertTrue(result.getSummary().contains("请补充"));
    }

    @Test
    void configInventoryUsesConfigKeyNodes() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        when(kgService.searchNodes("", "ConfigKey", 200)).thenReturn(List.of(
            Map.of("label", "av.cache.enabled", "type", "ConfigKey", "id", "ConfigKey:av.cache.enabled")
        ));
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(kgService, mock(KnowledgeManagementService.class));

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch(
            "列出所有配置项",
            route("inventory", "config", "all", "return_inventory"));

        assertEquals(1, result.getEntryPoints().size());
        assertEquals("av.cache.enabled", result.getEntryPoints().get(0).getTitle());
        assertEquals("配置项", result.getEntryPoints().get(0).getEntryPointType());
    }

    @Test
    void traceWithExplicitMethodDoesNotUseIntentDictionary() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        when(kgService.searchNodes("AvApi.query", "Method", 10)).thenReturn(List.of(
            Map.of("label", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)", "type", "Method")
        ));
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(kgService, kmService);
        QuestionRoute route = route("trace", "method", "selected_target", "deep_analyze");
        route.setTargetHints(List.of("AvApi.query"));

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch(
            "AvApi.query 调用了哪些方法",
            route);

        assertEquals(1, result.getEntryPoints().size());
        assertTrue(result.getEntryPoints().get(0).getMethodLabel().contains("AvApi#query"));
        verify(kgService).searchNodes("AvApi.query", "Method", 10);
        verifyNoInteractions(kmService);
    }

    @Test
    void traceWithSystemAliasFallsBackToSimpleClassMethodAlias() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        when(kgService.searchNodes("AvApi#query", "Method", 10)).thenReturn(List.of(
            Map.of("label", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)", "type", "Method")
        ));
        AnalysisTaskDispatcher dispatcher = new AnalysisTaskDispatcher(kgService, kmService);
        QuestionRoute route = route("trace", "method", "selected_target", "deep_analyze");
        route.setTargetHints(List.of("ATS.AVD.AvApi.query"));

        InteractiveAnalysisService.EntryPointResult result = dispatcher.dispatch(
            "ATS.AVD.AvApi.query 调用了哪些方法",
            route);

        assertEquals(1, result.getEntryPoints().size());
        assertTrue(result.getEntryPoints().get(0).getMethodLabel().contains("AvApi#query"));
        verify(kgService).searchNodes("ATS.AVD.AvApi.query", "Method", 10);
        verify(kgService).searchNodes("ATS.AVD.AvApi#query", "Method", 10);
        verify(kgService).searchNodes("AvApi#query", "Method", 10);
        verifyNoInteractions(kmService);
    }

    private QuestionRoute route(String taskType, String targetType, String scope, String nextAction) {
        QuestionRoute route = new QuestionRoute();
        route.setTaskType(taskType);
        route.setTargetType(targetType);
        route.setScope(scope);
        route.setNextAction(nextAction);
        route.setConfidence(0.9);
        return route;
    }
}
