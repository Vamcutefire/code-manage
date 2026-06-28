package org.example.smartcustomer.service.analysis;

import lombok.Data;

@Data
public class BranchPoint {
    private String id;
    private String methodLabel;
    private String condition;
    private String requiredFactKey;
    private String question;
    private String truePathLabel;
    private String falsePathLabel;
    private String trueTargetMethod;
    private String falseTargetMethod;
}
