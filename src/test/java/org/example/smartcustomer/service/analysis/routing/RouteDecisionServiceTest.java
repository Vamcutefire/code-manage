package org.example.smartcustomer.service.analysis.routing;

import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.QuestionUnderstandingResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RouteDecisionServiceTest {

    @Test
    void endpointInventoryWordsOverrideHighConfidenceLookupFromLlm() {
        QuestionUnderstandingResult understanding = new QuestionUnderstandingResult();
        understanding.setTaskType("lookup");
        understanding.setTargetType("endpoint");
        understanding.setBusinessTerms(List.of("余位"));
        understanding.setPossibleActions(List.of("查询"));
        understanding.setScope("all");
        understanding.setConfidence(0.95);
        EvidenceGroundingService.GroundedEvidence evidence = new EvidenceGroundingService.GroundedEvidence();
        evidence.setBusinessTerms(List.of("余位"));
        evidence.setEndpointTarget(true);

        QuestionRoute route = new RouteDecisionService().decide(
            "找到查询余位相关的所有接口",
            understanding,
            evidence);

        assertEquals("inventory", route.getTaskType());
        assertEquals("endpoint", route.getTargetType());
        assertEquals("business_domain", route.getScope());
        assertEquals("return_inventory", route.getNextAction());
    }
}
