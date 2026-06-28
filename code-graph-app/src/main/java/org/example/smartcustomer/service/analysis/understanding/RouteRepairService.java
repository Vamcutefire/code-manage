package org.example.smartcustomer.service.analysis.understanding;

import org.example.smartcustomer.client.DashScopeClient;
import org.springframework.stereotype.Service;

/**
 * LLM 结构化输出修复服务。
 *
 * 首轮输出不是合法 JSON 或 schema 不合法时，只重试一次，让模型按固定 schema 修复。
 */
@Service
public class RouteRepairService {

    public String repair(DashScopeClient client, String question, String invalidOutput, String error) {
        if (client == null) {
            throw new IllegalStateException("LLM 客户端不可用");
        }
        String prompt = "请把上一轮的问题理解结果修复为合法 JSON。不要输出解释，不要使用 Markdown。\n"
            + "原始问题：" + (question == null ? "" : question) + "\n"
            + "错误原因：" + (error == null ? "" : error) + "\n"
            + "上一轮输出：" + (invalidOutput == null ? "" : invalidOutput) + "\n"
            + "目标字段：taskType,targetType,businessTerms,entityHints,possibleActions,possibleTarget,scope,confidence,needsClarification,clarificationQuestions,reasons";
        return client.chat(systemPrompt(), prompt);
    }

    String systemPrompt() {
        return "你只负责修复 JSON。枚举值必须合法："
            + "taskType=inventory|diagnosis|trace|explain|impact|lookup|unknown；"
            + "targetType=endpoint|method|class|config|table|external_call|system|unknown；"
            + "scope=all|system|business_domain|selected_target。";
    }
}
