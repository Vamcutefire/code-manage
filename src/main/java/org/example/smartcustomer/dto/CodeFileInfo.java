package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CodeFileInfo {

    private String id;
    private String filePath;
    private String fileName;
    private String fileType;
    private String packageName;
    private String className;
    private List<String> methods;
    private long size;
    private String lastModified;
}