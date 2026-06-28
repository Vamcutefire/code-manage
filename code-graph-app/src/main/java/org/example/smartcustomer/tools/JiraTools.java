package org.example.smartcustomer.tools;

import org.example.smartcustomer.annotation.Tool;
import org.example.smartcustomer.dto.JiraIssue;
import org.example.smartcustomer.service.JiraService;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class JiraTools {

    private final JiraService jiraService;

    public JiraTools(JiraService jiraService) {
        this.jiraService = jiraService;
    }

    @Tool(name = "getJiraIssue", description = "获取Jira单内容", paramNames = {"jiraId"})
    public JiraIssue getJiraIssue(String jiraId) {
        return jiraService.getIssue(jiraId);
    }

    @Tool(name = "addJiraComment", description = "添加Jira评论", paramNames = {"jiraId", "comment"})
    public void addJiraComment(String jiraId, String comment) {
        jiraService.addComment(jiraId, comment);
    }

    @Tool(name = "resolveJiraIssue", description = "解决Jira单", paramNames = {"jiraId"})
    public void resolveJiraIssue(String jiraId) {
        jiraService.resolveIssue(jiraId);
    }

    @Tool(name = "addJiraLabels", description = "添加Jira标签", paramNames = {"jiraId", "labels"})
    public void addJiraLabels(String jiraId, List<String> labels) {
        jiraService.addLabels(jiraId, labels, org.example.smartcustomer.entity.JiraLabels.LabelType.PROBLEM_TYPE);
    }
}