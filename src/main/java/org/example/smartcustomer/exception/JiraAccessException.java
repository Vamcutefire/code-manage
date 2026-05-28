package org.example.smartcustomer.exception;

public class JiraAccessException extends BusinessException {

    public JiraAccessException(String message) {
        super(message, "JIRA_001");
    }

    public JiraAccessException(String jiraId, String reason) {
        super("Jira单 " + jiraId + " 访问失败: " + reason, "JIRA_001");
    }
}