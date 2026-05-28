package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.ApiResponse;
import org.example.smartcustomer.dto.JiraIssue;
import org.example.smartcustomer.entity.JiraLabels;
import org.example.smartcustomer.service.JiraService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/jira")
public class JiraController {

    private final JiraService jiraService;

    public JiraController(JiraService jiraService) {
        this.jiraService = jiraService;
    }

    /**
     * 获取Jira单内容
     */
    @GetMapping("/{jiraId}")
    public ApiResponse getJiraIssue(@PathVariable String jiraId) {
        JiraIssue issue = jiraService.getIssue(jiraId);
        return ApiResponse.success("获取成功", issue);
    }

    /**
     * 添加评论
     */
    @PostMapping("/{jiraId}/comment")
    public ApiResponse addComment(@PathVariable String jiraId, @RequestBody String comment) {
        jiraService.addComment(jiraId, comment);
        return ApiResponse.success("评论已添加");
    }

    /**
     * 解决Jira单
     */
    @PostMapping("/{jiraId}/resolve")
    public ApiResponse resolveIssue(@PathVariable String jiraId) {
        jiraService.resolveIssue(jiraId);
        return ApiResponse.success("Jira单已解决");
    }

    /**
     * 添加标签
     */
    @PostMapping("/{jiraId}/labels")
    public ApiResponse addLabels(@PathVariable String jiraId, @RequestBody List<String> labels) {
        jiraService.addLabels(jiraId, labels, JiraLabels.LabelType.PROBLEM_TYPE);
        return ApiResponse.success("标签已添加");
    }

    /**
     * 获取Jira单的标签
     */
    @GetMapping("/{jiraId}/labels")
    public ApiResponse getLabels(@PathVariable String jiraId) {
        List<JiraLabels> labels = jiraService.getLabelsByJiraId(jiraId);
        return ApiResponse.success("获取成功", labels);
    }
}