package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MethodAnalysis {

    private String className;
    private String methodName;
    private String filePath;
    private int startLine;
    private int endLine;
    private String methodSignature;
    private String methodBody;
    private List<String> parameters;
    private String returnType;
    private List<String> calledMethods;
}