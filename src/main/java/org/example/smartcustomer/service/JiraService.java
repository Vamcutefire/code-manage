package org.example.smartcustomer.service;

import org.example.smartcustomer.client.JiraClient;
import org.example.smartcustomer.dto.JiraIssue;
import org.example.smartcustomer.exception.JiraAccessException;
import org.example.smartcustomer.entity.JiraLabels;
import org.example.smartcustomer.repository.JiraLabelsRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class JiraService {

    private final JiraClient jiraClient;
    private final JiraLabelsRepository jiraLabelsRepository;

    public JiraService(JiraClient jiraClient, JiraLabelsRepository jiraLabelsRepository) {
        this.jiraClient = jiraClient;
        this.jiraLabelsRepository = jiraLabelsRepository;
    }

    public JiraIssue getIssue(String jiraId) {
        try {
            return jiraClient.getIssue(jiraId);
        } catch (Exception e) {
            throw new JiraAccessException(jiraId, e.getMessage());
        }
    }

    public void addComment(String jiraId, String comment) {
        try {
            jiraClient.addComment(jiraId, comment);
        } catch (Exception e) {
            throw new JiraAccessException(jiraId, "添加评论失败: " + e.getMessage());
        }
    }

    public void resolveIssue(String jiraId) {
        // 使用Jira的"Resolve Issue"过渡ID（通常是"5"或类似值）
        jiraClient.updateStatus(jiraId, "5");
    }

    public void addLabels(String jiraId, List<String> labels, JiraLabels.LabelType labelType) {
        try {
            jiraClient.addLabels(jiraId, labels);

            // 同时保存到本地数据库
            for (String label : labels) {
                JiraLabels jiraLabel = new JiraLabels();
                jiraLabel.setJiraId(jiraId);
                jiraLabel.setLabel(label);
                jiraLabel.setLabelType(labelType);
                jiraLabelsRepository.save(jiraLabel);
            }
        } catch (Exception e) {
            throw new JiraAccessException(jiraId, "添加标签失败: " + e.getMessage());
        }
    }

    public List<JiraLabels> getLabelsByJiraId(String jiraId) {
        return jiraLabelsRepository.findByJiraId(jiraId);
    }

    public List<JiraLabels> findSimilarByLabels(List<String> labels) {
        List<JiraLabels> similarCases = List.of();
        for (String label : labels) {
            similarCases.addAll(jiraLabelsRepository.findByLabel(label));
        }
        return similarCases;
    }
}