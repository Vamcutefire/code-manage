package org.example.smartcustomer.service.analysis;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class AnalysisNextStep {
    private String nextAction;
    private String message;
    private String selectedPathId;
    private List<PathCandidate> pathCandidates = new ArrayList<>();
    private List<UnknownFact> missingFacts = new ArrayList<>();
}
