package org.example.smartcustomer.service.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BranchPointDetectorTest {

    @Test
    void detectsRequestOptionBranches() {
        BranchPointDetector detector = new BranchPointDetector();

        List<BranchPoint> points = detector.detect("AvApi#query()",
            "if (request.isOn(AvOption.combineWithFlt)) { result = combineWithFltService.av(request); }");

        assertEquals(1, points.size());
        assertEquals("request.options.combineWithFlt", points.get(0).getRequiredFactKey());
    }

    @Test
    void detectsCommonRequestAndUtilityBranches() {
        BranchPointDetector detector = new BranchPointDetector();

        List<BranchPoint> points = detector.detect("AvApi#queryRealTime()",
            "if(request.isIncludeSav()) { checkSav(); }\n" +
                "if (StringUtils.isNotEmpty(request.getAvSource())) { forceSource(); }\n" +
                "if (Objects.equals(request.getResultType(), EnumResultType.T)) { transfer(); }");

        assertEquals(3, points.size());
        assertEquals("request.includeSav", points.get(0).getRequiredFactKey());
        assertEquals("request.avSource.present", points.get(1).getRequiredFactKey());
        assertEquals("request.resultType.equals.EnumResultType.T", points.get(2).getRequiredFactKey());
    }
}
