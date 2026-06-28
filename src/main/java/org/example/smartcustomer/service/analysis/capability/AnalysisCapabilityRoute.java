package org.example.smartcustomer.service.analysis.capability;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class AnalysisCapabilityRoute {
    private String capability = "unknown";
    private String label = "未知功能";
    private double confidence;
    private String reason = "";
    private boolean needsUserConfirmation;
    private List<AnalysisCapabilityOption> alternatives = new ArrayList<>();
}
