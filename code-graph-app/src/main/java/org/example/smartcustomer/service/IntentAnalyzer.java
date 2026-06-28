package org.example.smartcustomer.service;

import org.example.smartcustomer.dto.Intent;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class IntentAnalyzer {

    // Jira单号正则: 如 PROJ-123, ATS-456
    private static final Pattern JIRA_PATTERN = Pattern.compile("([A-Z]+-\\d+)");

    // 类名.方法名 正则: 如 UserService.checkUser()
    private static final Pattern METHOD_PATTERN = Pattern.compile(
        "([A-Za-z][A-Za-z0-9]*)\\.([A-Za-z][A-Za-z0-9]*)\\(\\)"
    );

    // 类名正则（大驼峰）
    private static final Pattern CLASS_PATTERN = Pattern.compile(
        "\\b([A-Z][A-Za-z0-9]{2,})\\b"
    );

    // 问题关键字列表
    private static final List<String> PROBLEM_KEYWORDS = Arrays.asList(
        "数据库", "服务", "API", "接口", "超时", "报错", "异常",
        "重启", "配置", "日志", "连接", "性能", "内存", "CPU",
        "线程", "死锁", "慢查询", "缓存", "网络", "空指针",
        "NullPointerException", "timeout", "error"
    );

    // 操作名称列表
    private static final List<String> OPERATION_NAMES = Arrays.asList(
        "退票", "改签", "退款", "取消订单", "修改订单", "查询订单",
        "支付", "出票", "验票", "登机"
    );

    public Intent analyze(String userMessage) {
        Intent intent = new Intent();
        intent.setOriginalMessage(userMessage);
        intent.setKeywords(new ArrayList<>());

        // 1. 识别Jira单号
        Matcher jiraMatcher = JIRA_PATTERN.matcher(userMessage);
        if (jiraMatcher.find()) {
            intent.setHasJiraId(true);
            intent.setJiraId(jiraMatcher.group(1));
        }

        // 2. 识别类名和方法名
        Matcher methodMatcher = METHOD_PATTERN.matcher(userMessage);
        if (methodMatcher.find()) {
            intent.setHasCodeReference(true);
            intent.setClassName(methodMatcher.group(1));
            intent.setMethodName(methodMatcher.group(2));
        }

        // 3. 提取关键词
        List<String> keywords = new ArrayList<>();
        for (String keyword : PROBLEM_KEYWORDS) {
            if (userMessage.contains(keyword)) {
                keywords.add(keyword);
            }
        }
        intent.setKeywords(keywords);

        // 4. 判断问题类型
        if (!keywords.isEmpty()) {
            intent.setProblemType(keywords.get(0));
        }

        // 5. 识别操作名称
        for (String operation : OPERATION_NAMES) {
            if (userMessage.contains(operation)) {
                intent.setOperationName(operation);
                keywords.add(operation);
                break;
            }
        }

        return intent;
    }

    /**
     * 从用户输入中提取可能的操作名称
     */
    public String extractOperationName(String userMessage) {
        for (String operation : OPERATION_NAMES) {
            if (userMessage.contains(operation)) {
                return operation;
            }
        }

        // 尝试从Jira标题或描述中提取（如果有）
        Matcher jiraMatcher = JIRA_PATTERN.matcher(userMessage);
        if (jiraMatcher.find()) {
            // 暂时返回null，后续可结合Jira内容分析
            return null;
        }

        return null;
    }

    /**
     * 判断是否需要代码分析
     */
    public boolean needCodeAnalysis(Intent intent) {
        return intent.isHasCodeReference() ||
               intent.getKeywords().stream()
                   .anyMatch(k -> k.contains("代码") || k.contains("方法") || k.contains("类"));
    }
}