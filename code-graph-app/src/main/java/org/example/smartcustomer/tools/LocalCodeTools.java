package org.example.smartcustomer.tools;

import org.example.smartcustomer.annotation.Tool;
import org.example.smartcustomer.dto.CodeFileInfo;
import org.example.smartcustomer.dto.CodeSearchResult;
import org.example.smartcustomer.dto.MethodAnalysis;
import org.example.smartcustomer.service.LocalCodeService;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class LocalCodeTools {

    private final LocalCodeService localCodeService;

    public LocalCodeTools(LocalCodeService localCodeService) {
        this.localCodeService = localCodeService;
    }

    @Tool(name = "findCodeFile", description = "查找代码文件（按类名）", paramNames = {"className"})
    public CodeFileInfo findCodeFile(String className) {
        return localCodeService.findClassFile(className);
    }

    @Tool(name = "readCodeFile", description = "读取代码文件内容", paramNames = {"filePath"})
    public String readCodeFile(String filePath) {
        return localCodeService.readFileContent(filePath);
    }

    @Tool(name = "searchCodeKeyword", description = "搜索代码关键词", paramNames = {"keyword"})
    public List<CodeSearchResult> searchCodeKeyword(String keyword) {
        return localCodeService.searchCodeKeyword(keyword);
    }

    @Tool(name = "analyzeMethod", description = "分析方法代码", paramNames = {"className", "methodName"})
    public MethodAnalysis analyzeMethod(String className, String methodName) {
        return localCodeService.analyzeMethod(className, methodName);
    }

    @Tool(name = "locateError", description = "定位错误代码位置", paramNames = {"className", "errorHint"})
    public String locateError(String className, String errorHint) {
        return localCodeService.locateProblem(className, errorHint);
    }
}