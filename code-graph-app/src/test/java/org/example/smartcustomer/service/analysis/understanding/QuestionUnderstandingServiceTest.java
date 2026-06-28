package org.example.smartcustomer.service.analysis.understanding;

import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.service.analysis.QuestionUnderstandingResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuestionUnderstandingServiceTest {

    @Test
    void parsesStructuredLlmResult() {
        DashScopeClient client = mock(DashScopeClient.class);
        when(client.chat(anyString(), anyString())).thenReturn("{\n"
            + "  \"taskType\":\"inventory\",\n"
            + "  \"targetType\":\"endpoint\",\n"
            + "  \"businessTerms\":[\"余位查询\",\"实时余位\"],\n"
            + "  \"entityHints\":[\"AvApi.query\"],\n"
            + "  \"possibleActions\":[\"查询\",\"盘点\"],\n"
            + "  \"possibleTarget\":\"接口\",\n"
            + "  \"scope\":\"business_domain\",\n"
            + "  \"confidence\":0.88,\n"
            + "  \"needsClarification\":false\n"
            + "}");
        QuestionUnderstandingService service = new QuestionUnderstandingService(client);

        QuestionUnderstandingResult result = service.understand("请理解余位查询入口这个问题");

        assertEquals("inventory", result.getTaskType());
        assertEquals("endpoint", result.getTargetType());
        assertEquals("business_domain", result.getScope());
        assertTrue(result.getBusinessTerms().contains("余位查询"));
        assertTrue(result.getEntityHints().contains("AvApi.query"));
        assertFalse(result.isNeedsClarification());
    }

    @Test
    void repairsInvalidStructuredOutputOnce() {
        DashScopeClient client = mock(DashScopeClient.class);
        when(client.chat(anyString(), anyString()))
            .thenReturn("我觉得是查接口")
            .thenReturn("{\"taskType\":\"inventory\",\"targetType\":\"endpoint\",\"businessTerms\":[\"余位查询\"],\"scope\":\"business_domain\",\"confidence\":0.81}");
        QuestionUnderstandingService service = new QuestionUnderstandingService(client);

        QuestionUnderstandingResult result = service.understand("请理解余位查询入口这个问题");

        assertEquals("inventory", result.getTaskType());
        assertEquals("business_domain", result.getScope());
        assertTrue(result.getBusinessTerms().contains("余位查询"));
        verify(client, times(2)).chat(anyString(), anyString());
    }

    @Test
    void unavailableLlmProducesUncertainUnderstanding() {
        DashScopeClient client = mock(DashScopeClient.class);
        when(client.chat(anyString(), anyString())).thenThrow(new RuntimeException("timeout"));
        QuestionUnderstandingService service = new QuestionUnderstandingService(client);

        QuestionUnderstandingResult result = service.understand("这个怎么回事");

        assertEquals("unknown", result.getTaskType());
        assertTrue(result.isNeedsClarification());
        assertTrue(result.getReasons().stream().anyMatch(reason -> reason.contains("LLM")));
    }

    @Test
    void clearEndpointInventoryCommandStillUsesLlmUnderstanding() {
        DashScopeClient client = mock(DashScopeClient.class);
        when(client.chat(anyString(), anyString())).thenReturn("{\"taskType\":\"inventory\",\"targetType\":\"endpoint\","
            + "\"businessTerms\":[\"余位\"],\"possibleActions\":[\"查找\"],\"possibleTarget\":\"接口\","
            + "\"scope\":\"business_domain\",\"confidence\":0.88,\"needsClarification\":false}");
        QuestionUnderstandingService service = new QuestionUnderstandingService(client);

        QuestionUnderstandingResult result = service.understand("找到查询余位相关的所有接口");

        assertEquals("inventory", result.getTaskType());
        assertEquals("endpoint", result.getTargetType());
        assertEquals("business_domain", result.getScope());
        assertTrue(result.getBusinessTerms().contains("余位"));
        verify(client).chat(anyString(), anyString());
    }
}
