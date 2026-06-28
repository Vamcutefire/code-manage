package org.example.smartcustomer.service;

import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuestionRouterServiceTest {

    @Test
    void routesEndpointInventoryToDeterministicInventory() {
        QuestionRouterService router = new QuestionRouterService(
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class));

        QuestionRoute route = router.route("系统有哪些API端点");

        assertEquals("inventory", route.getTaskType());
        assertEquals("endpoint", route.getTargetType());
        assertEquals("all", route.getScope());
        assertEquals("return_inventory", route.getNextAction());
        assertTrue(route.getConfidence() >= 0.8);
    }

    @Test
    void routesConfigInventory() {
        QuestionRouterService router = new QuestionRouterService(
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class));

        QuestionRoute route = router.route("列出所有配置项");

        assertEquals("inventory", route.getTaskType());
        assertEquals("config", route.getTargetType());
        assertEquals("return_inventory", route.getNextAction());
    }

    @Test
    void routesRealtimeNoDataAsDiagnosis() {
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        when(kmService.matchIntents("ats-avd", "实时余位查询没有数据返回可能是什么原因"))
            .thenReturn(List.of());
        QuestionRouterService router = new QuestionRouterService(
            mock(KnowledgeGraphQueryService.class),
            kmService);

        QuestionRoute route = router.route("实时余位查询没有数据返回可能是什么原因");

        assertEquals("diagnosis", route.getTaskType());
        assertEquals("business_domain", route.getScope());
        assertEquals("return_candidates", route.getNextAction());
        assertTrue(route.getTargetHints().contains("实时余位查询"));
    }

    @Test
    void routesMethodTraceAndKeepsMethodHint() {
        KnowledgeGraphQueryService kgService = mock(KnowledgeGraphQueryService.class);
        when(kgService.searchNodes("AvApi.query", "Method", 5)).thenReturn(List.of(
            Map.of("label", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)")
        ));
        QuestionRouterService router = new QuestionRouterService(
            kgService,
            mock(KnowledgeManagementService.class));

        QuestionRoute route = router.route("AvApi.query 调用了哪些方法");

        assertEquals("trace", route.getTaskType());
        assertEquals("method", route.getTargetType());
        assertEquals("selected_target", route.getScope());
        assertEquals("deep_analyze", route.getNextAction());
        assertTrue(route.getTargetHints().contains("AvApi.query"));
    }

    @Test
    void routesImpactQuestion() {
        QuestionRouterService router = new QuestionRouterService(
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class));

        QuestionRoute route = router.route("combineWithFlt 影响哪些链路");

        assertEquals("impact", route.getTaskType());
        assertEquals("method", route.getTargetType());
        assertEquals("return_candidates", route.getNextAction());
    }

    @Test
    void routesBusinessDomainEndpointInventoryWithoutReturningAllEndpoints() {
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        IntentDictBuilder intent = new IntentDictBuilder()
            .intent("余位查询")
            .keywords("余位,实时余位,查询余位")
            .synonyms("库存,票量");
        when(kmService.matchIntents("ats-avd", "找到查询余位相关的所有接口"))
            .thenReturn(List.of(intent.build()));
        QuestionRouterService router = new QuestionRouterService(
            mock(KnowledgeGraphQueryService.class),
            kmService);

        QuestionRoute route = router.route("找到查询余位相关的所有接口");

        assertEquals("inventory", route.getTaskType());
        assertEquals("endpoint", route.getTargetType());
        assertEquals("business_domain", route.getScope());
        assertEquals("return_inventory", route.getNextAction());
        assertTrue(route.getBusinessTerms().contains("余位查询"));
        assertTrue(route.getTargetHints().contains("余位查询"));
    }

    @Test
    void unclearQuestionUsesClarificationModeInsteadOfGuessingARoute() {
        QuestionRouterService router = new QuestionRouterService(
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class));

        QuestionRoute route = router.route("这个怎么回事");

        assertEquals("clarification", route.getMode());
        assertEquals("ask_clarification", route.getNextAction());
        assertTrue(route.isNeedsClarification());
        assertTrue(route.getClarificationQuestions().stream().anyMatch(q -> q.contains("接口") || q.contains("方法")));
    }

    private static class IntentDictBuilder {
        private final org.example.smartcustomer.entity.IntentDict intent = new org.example.smartcustomer.entity.IntentDict();

        IntentDictBuilder intent(String value) {
            intent.setIntent(value);
            return this;
        }

        IntentDictBuilder keywords(String value) {
            intent.setKeywords(value);
            return this;
        }

        IntentDictBuilder synonyms(String value) {
            intent.setSynonyms(value);
            return this;
        }

        org.example.smartcustomer.entity.IntentDict build() {
            return intent;
        }
    }
}
