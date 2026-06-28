package org.example.smartcustomer.service.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PathCandidateServiceTest {

    @Test
    void createsTwoCandidatesWhenBranchFactIsUnknown() {
        PathCandidateService service = new PathCandidateService();
        AnalysisSessionState state = new AnalysisSessionState();
        state.setSelectedEntryPoint("AvApi#query");

        BranchPoint branch = new BranchPoint();
        branch.setId("bp-1");
        branch.setRequiredFactKey("request.options.combineWithFlt");
        branch.setTruePathLabel("组合航班路径");
        branch.setFalsePathLabel("普通 AV 路径");
        state.setBranchPoints(List.of(branch));

        List<PathCandidate> candidates = service.buildCandidates(state);

        assertEquals(2, candidates.size());
        assertEquals("request.options.combineWithFlt=true", candidates.get(0).getAssumption());
        assertEquals("request.options.combineWithFlt=false", candidates.get(1).getAssumption());
    }

    @Test
    void createsCombinationCandidatesForMultipleUnknownBranches() {
        PathCandidateService service = new PathCandidateService();
        AnalysisSessionState state = new AnalysisSessionState();
        state.setSelectedEntryPoint("AvApi#queryRealTime");

        BranchPoint includeSav = new BranchPoint();
        includeSav.setId("bp-1");
        includeSav.setRequiredFactKey("request.includeSav");
        includeSav.setTruePathLabel("查婴儿票");
        includeSav.setFalsePathLabel("不查婴儿票");

        BranchPoint resultType = new BranchPoint();
        resultType.setId("bp-2");
        resultType.setRequiredFactKey("request.resultType.equals.EnumResultType.T");
        resultType.setTruePathLabel("中转结果");
        resultType.setFalsePathLabel("非中转结果");
        state.setBranchPoints(List.of(includeSav, resultType));

        List<PathCandidate> candidates = service.buildCandidates(state);

        assertEquals(4, candidates.size());
        assertEquals("request.includeSav=true;request.resultType.equals.EnumResultType.T=true",
            candidates.get(0).getAssumption());
    }
}
