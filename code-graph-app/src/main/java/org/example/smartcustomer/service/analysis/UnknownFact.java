package org.example.smartcustomer.service.analysis;

import lombok.Data;

@Data
public class UnknownFact {
    private String factKey;
    private String label;
    private String source;
    private String reason;
    private String example;
    private String status = "unknown";
    private String value;
}
