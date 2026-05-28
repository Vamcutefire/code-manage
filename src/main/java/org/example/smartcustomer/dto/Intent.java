package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Intent {

    private boolean hasJiraId;
    private String jiraId;

    private boolean hasCodeReference;
    private String className;
    private String methodName;

    private List<String> keywords;
    private String problemType;

    private String operationName;    // 操作名称（退票、改签等）

    private String originalMessage;
}