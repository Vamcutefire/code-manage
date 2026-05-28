package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CodeSearchResult {

    private String filePath;
    private String fileName;
    private String className;
    private int lineNumber;
    private String matchedContent;
    private String contextBefore;
    private String contextAfter;
}