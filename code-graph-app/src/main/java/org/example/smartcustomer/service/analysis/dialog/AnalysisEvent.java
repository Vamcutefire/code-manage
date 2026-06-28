package org.example.smartcustomer.service.analysis.dialog;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 智能对话事件。
 *
 * 负责：
 * - 承载一次分析过程中的阶段、消息和结构化上下文。
 *
 * 不负责：
 * - 生成事件内容、写数据库或推送 SSE。
 */
@Data
public class AnalysisEvent {
    private String conversationId;
    private AnalysisStage stage;
    private String message;
    private Map<String, Object> payload = new LinkedHashMap<>();
    private LocalDateTime createdAt = LocalDateTime.now();
}
