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

        List<UnknownFact> facts = collector.collect(List.of(branch),
            "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest, javax.servlet.http.HttpServletRequest)");

        assertTrue(facts.stream().anyMatch(f -> "request.options.combineWithFlt".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> "request.systemId".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> "request.sysCode".equals(f.getFactKey())));
        assertEquals("unknown", facts.get(0).getStatus());
    }

    @Test
    void collectsRealtimeAvRequestFactsBeforeAnalysis() {
        UnknownFactCollector collector = new UnknownFactCollector();

        List<UnknownFact> facts = collector.collect(List.of(),
            "com.tuniu.avd.web.api.AvApi#queryRealTime(com.tuniu.avd.intf.dto.av.RealAvRequest)");

        assertTrue(facts.stream().anyMatch(f -> "request.flightNo".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> "request.orgAirport".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> "request.dstAirport".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> "request.avSource".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> f.getReason().contains("实时余位")));
    }

    @Test
    void collectsRealtimeCheckFactsBeforeAnalysis() {
        UnknownFactCollector collector = new UnknownFactCollector();

        List<UnknownFact> facts = collector.collect(List.of(),
            "com.tuniu.avd.web.api.AvailRealtimeApi#queryAvailRealtime(List<AirAvailRealTime>, String)");

        assertTrue(facts.stream().anyMatch(f -> "request.airAvailRealTimeList".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> "request.systemId".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> f.getReason().contains("验舱验价实时余位")));
    }

    @Test
    void collectsDtoFieldsFromMethodSignature() {
        DtoFieldResolver resolver = new DtoFieldResolver(null) {
            @Override
            public List<DtoField> resolveFields(String qualifiedClassName) {
                DtoField flightNo = new DtoField();
                flightNo.setName("flightNo");
                flightNo.setType("String");
                DtoField departureDate = new DtoField();
                departureDate.setName("departureDate");
                departureDate.setType("String");
                return List.of(flightNo, departureDate);
            }
        };
        UnknownFactCollector collector = new UnknownFactCollector(resolver);

        List<UnknownFact> facts = collector.collect(List.of(),
            "com.example.Api#query(com.example.AvRequest)");

        assertTrue(facts.stream().anyMatch(f -> "request.flightNo".equals(f.getFactKey())));
        assertTrue(facts.stream().anyMatch(f -> "request.departureDate".equals(f.getFactKey())));
    }
}
