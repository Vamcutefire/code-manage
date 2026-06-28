package org.example.smartcustomer.service.analysis;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
public class AnalysisSessionState {
    private String conversationId;
    private String question;
    private String selectedSystem;
    private String selectedEntryPoint;
    private Map<String, String> knownFacts = new LinkedHashMap<>();
    private List<UnknownFact> unknownFacts = new ArrayList<>();
    private List<BranchPoint> branchPoints = new ArrayList<>();
    private List<PathCandidate> pathCandidates = new ArrayList<>();
    private String activePathId;
    private boolean llmContextIncluded;
}
