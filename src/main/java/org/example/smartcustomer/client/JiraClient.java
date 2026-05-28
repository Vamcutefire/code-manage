package org.example.smartcustomer.client;

import org.example.smartcustomer.config.JiraConfig;
import org.example.smartcustomer.dto.JiraIssue;
import org.example.smartcustomer.dto.JiraComment;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

@Component
public class JiraClient {

    private final JiraConfig jiraConfig;
    private final RestTemplate restTemplate;

    public JiraClient(JiraConfig jiraConfig) {
        this.jiraConfig = jiraConfig;
        this.restTemplate = new RestTemplate();
    }

    private HttpHeaders createHeaders() {
        HttpHeaders headers = new HttpHeaders();
        String auth = jiraConfig.getUsername() + ":" + jiraConfig.getPassword();
        String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
        headers.set("Authorization", "Basic " + encodedAuth);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    public JiraIssue getIssue(String issueKey) {
        String url = jiraConfig.getIssueApiUrl() + "/" + issueKey;

        HttpHeaders headers = createHeaders();
        HttpEntity<String> entity = new HttpEntity<>(headers);

        try {
            ResponseEntity<JiraIssue> response = restTemplate.exchange(
                url, HttpMethod.GET, entity, JiraIssue.class);

            return response.getBody();
        } catch (Exception e) {
            throw new RuntimeException("获取Jira单失败: " + e.getMessage());
        }
    }

    public void addComment(String issueKey, String commentBody) {
        String url = jiraConfig.getIssueApiUrl() + "/" + issueKey + "/comment";

        HttpHeaders headers = createHeaders();
        JiraComment comment = new JiraComment(commentBody);
        HttpEntity<JiraComment> entity = new HttpEntity<>(comment, headers);

        try {
            restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
        } catch (Exception e) {
            throw new RuntimeException("添加Jira评论失败: " + e.getMessage());
        }
    }

    public void updateStatus(String issueKey, String transitionId) {
        String url = jiraConfig.getIssueApiUrl() + "/" + issueKey + "/transitions";

        HttpHeaders headers = createHeaders();
        String body = "{\"transition\":{\"id\":\"" + transitionId + "\"}}";
        HttpEntity<String> entity = new HttpEntity<>(body, headers);

        try {
            restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
        } catch (Exception e) {
            throw new RuntimeException("更新Jira状态失败: " + e.getMessage());
        }
    }

    public void addLabels(String issueKey, List<String> labels) {
        String url = jiraConfig.getIssueApiUrl() + "/" + issueKey;

        HttpHeaders headers = createHeaders();
        String labelsJson = labels.stream()
            .map(l -> "\"" + l + "\"")
            .reduce((a, b) -> a + "," + b)
            .orElse("");
        String body = "{\"fields\":{\"labels\":[" + labelsJson + "]}}";

        HttpEntity<String> entity = new HttpEntity<>(body, headers);

        try {
            restTemplate.exchange(url, HttpMethod.PUT, entity, String.class);
        } catch (Exception e) {
            throw new RuntimeException("添加Jira标签失败: " + e.getMessage());
        }
    }
}