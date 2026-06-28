package org.example.smartcustomer.service.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactParsingServiceTest {

    @Test
    void parsesJsonMaterialIntoEditableFacts() {
        FactParsingService service = new FactParsingService();
        List<UnknownFact> expectedFacts = List.of(
            fact("request.options.combineWithFlt", "是否组合航班查询"),
            fact("request.systemId", "请求 systemId"),
            fact("request.sysCode", "请求 sysCode")
        );

        FactParsingService.ParseResult result = service.parse("{\"systemId\":123,\"sysCode\":\"APP\",\"options\":[\"combineWithFlt\"]}", expectedFacts);

        assertEquals(3, result.getParsedFacts().size());
        assertTrue(result.getParsedFacts().stream().anyMatch(f ->
            "request.options.combineWithFlt".equals(f.getFactKey())
                && "true".equals(f.getValue())
                && f.getConfidence() >= 0.9
                && f.isEditable()
                && !f.isConfirmed()));
        assertTrue(result.getParsedFacts().stream().anyMatch(f ->
            "request.systemId".equals(f.getFactKey()) && "123".equals(f.getValue())));
        assertTrue(result.getParsedFacts().stream().anyMatch(f ->
            "request.sysCode".equals(f.getFactKey()) && "APP".equals(f.getValue())));
    }

    @Test
    void parsesChineseMaterialAndKeepsUnresolvedFacts() {
        FactParsingService service = new FactParsingService();
        List<UnknownFact> expectedFacts = List.of(
            fact("request.options.combineWithFlt", "是否组合航班查询"),
            fact("request.systemId", "请求 systemId"),
            fact("request.options.readCacheOnly", "是否只读缓存")
        );

        FactParsingService.ParseResult result = service.parse("这是组合航班查询，系统号是 123", expectedFacts);

        assertTrue(result.getParsedFacts().stream().anyMatch(f ->
            "request.options.combineWithFlt".equals(f.getFactKey()) && "true".equals(f.getValue())));
        assertTrue(result.getParsedFacts().stream().anyMatch(f ->
            "request.systemId".equals(f.getFactKey()) && "123".equals(f.getValue())));
        assertTrue(result.getMissingFacts().stream().anyMatch(f ->
            "request.options.readCacheOnly".equals(f.getFactKey())));
    }

    private UnknownFact fact(String key, String label) {
        UnknownFact fact = new UnknownFact();
        fact.setFactKey(key);
        fact.setLabel(label);
        fact.setReason("影响路径判断");
        return fact;
    }
}
