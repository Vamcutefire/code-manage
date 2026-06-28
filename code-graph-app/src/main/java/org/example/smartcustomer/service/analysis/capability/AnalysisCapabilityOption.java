package org.example.smartcustomer.service.analysis.capability;

import lombok.Data;

@Data
public class AnalysisCapabilityOption {
    private String capability;
    private String label;
    private double confidence;
    private String reason;
}
