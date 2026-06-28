package org.example.smartcustomer.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SimilarCaseResult {

    private String jiraId;              // 相似案例的Jira号
    private String title;               // 案例标题
    private String problemSummary;      // 问题摘要
    private String solutionSummary;     // 解决方案摘要
    private float similarityScore;      // 相似度分数(0-1)
    private List<String> tags;          // 标签列表
    private String problemType;         // 问题类型
    private String solutionType;        // 解决方式
    private String matchedKeywords;     // 匹配的关键字
}