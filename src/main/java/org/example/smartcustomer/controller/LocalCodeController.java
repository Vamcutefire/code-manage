package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.ApiResponse;
import org.example.smartcustomer.dto.CodeFileInfo;
import org.example.smartcustomer.dto.CodeSearchResult;
import org.example.smartcustomer.dto.MethodAnalysis;
import org.example.smartcustomer.entity.CodeFileIndex;
import org.example.smartcustomer.service.CodeIndexService;
import org.example.smartcustomer.service.LocalCodeService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/code")
public class LocalCodeController {

    private final LocalCodeService localCodeService;
    private final CodeIndexService codeIndexService;

    public LocalCodeController(LocalCodeService localCodeService, CodeIndexService codeIndexService) {
        this.localCodeService = localCodeService;
        this.codeIndexService = codeIndexService;
    }

    /**
     * 查找类文件
     */
    @GetMapping("/class/{className}")
    public ApiResponse findClassFile(@PathVariable String className) {
        CodeFileInfo info = localCodeService.findClassFile(className);
        if (info == null) {
            return ApiResponse.error("类文件不存在: " + className);
        }
        return ApiResponse.success("查找成功", info);
    }

    /**
     * 读取文件内容
     */
    @GetMapping("/file")
    public ApiResponse readFileContent(@RequestParam String filePath) {
        String content = localCodeService.readFileContent(filePath);
        return ApiResponse.success("读取成功", content);
    }

    /**
     * 搜索代码关键词
     */
    @GetMapping("/search")
    public ApiResponse searchCode(@RequestParam String keyword) {
        List<CodeSearchResult> results = localCodeService.searchCodeKeyword(keyword);
        return ApiResponse.success("搜索成功", results);
    }

    /**
     * 分析方法
     */
    @GetMapping("/method")
    public ApiResponse analyzeMethod(@RequestParam String className,
                                       @RequestParam String methodName) {
        MethodAnalysis analysis = localCodeService.analyzeMethod(className, methodName);
        if (analysis == null) {
            return ApiResponse.error("方法不存在: " + className + "." + methodName);
        }
        return ApiResponse.success("分析成功", analysis);
    }

    /**
     * 定位错误
     */
    @GetMapping("/locate")
    public ApiResponse locateError(@RequestParam String className,
                                    @RequestParam String errorHint) {
        String result = localCodeService.locateProblem(className, errorHint);
        return ApiResponse.success("定位成功", result);
    }

    /**
     * 刷新代码索引
     */
    @PostMapping("/index/refresh")
    public ApiResponse refreshIndex() {
        codeIndexService.refreshIndex();
        return ApiResponse.success("索引刷新成功");
    }

    /**
     * 获取代码文件索引列表
     */
    @GetMapping("/index/list")
    public ApiResponse getIndexList() {
        List<CodeFileIndex> indexes = codeIndexService.searchFiles("");
        return ApiResponse.success("获取成功", indexes);
    }
}