package org.example.smartcustomer.service.analysis;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class PathCandidate {
    private String pathId;
    private String label;
    private String assumption;
    private String branchPointId;
    private List<String> methods = new ArrayList<>();
    private List<String> missingFacts = new ArrayList<>();
}
