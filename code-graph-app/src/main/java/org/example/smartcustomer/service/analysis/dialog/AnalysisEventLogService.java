package org.example.smartcustomer.service.analysis.dialog;

import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 智能对话事件日志服务。
 *
 * 负责：
 * - 统一生成前端可展示的状态流转消息。
 * - 统一记录智能对话业务事件，后续可扩展为持久化审计日志。
 *
 * 不负责：
 * - 替代 slf4j 的系统日志。
 * - 决定问题意图、查询图谱或调用 LLM。
 *
 * 输入：
 * - QuestionRoute、阶段枚举、业务消息和结构化上下文。
 *
 * 输出：
 * - 状态消息列表或 AnalysisEvent。
 */
@Slf4j
@Service
public class AnalysisEventLogService {

    public List<String> routeStatusMessages(QuestionRoute route) {
        List<String> messages = new ArrayList<>();
        // 这些文案会直接显示在对话框里，因此保持短句、可解释、面向用户。
        messages.add("状态：理解问题");
        if (route.getCapabilityLabel() != null && !"不确定".equals(route.getCapabilityLabel())) {
            messages.add("功能方向：" + route.getCapabilityLabel());
        }
        if ("ask_capability_confirmation".equals(route.getNextAction()) || route.isNeedsCapabilityConfirmation()) {
            messages.add("识别结果：需要确认功能方向");
            messages.add("下一步：请选择线上问题排查、需求分析、代码理解等功能");
            return messages;
        }
        if ("clarification".equals(route.getMode()) || route.isNeedsClarification()) {
            messages.add("识别结果：需要补充信息");
            messages.add("下一步：请确认分析对象或补充业务域、接口、方法、入参");
            return messages;
        }
        messages.add("已识别问题类型：" + taskName(route.getTaskType(), route.getTargetType()));
        messages.add("目标对象：" + targetName(route.getTargetType()));
        if ("inventory".equals(route.getTaskType()) && "endpoint".equals(route.getTargetType())) {
            messages.add("查询范围：" + ("business_domain".equals(route.getScope())
                ? "业务域相关 API"
                : "当前系统全部 API"));
            messages.add("数据源：Neo4j Endpoint");
        } else if ("inventory".equals(route.getTaskType())) {
            messages.add("查询范围：" + ("business_domain".equals(route.getScope())
                ? "业务域相关 " + targetName(route.getTargetType())
                : "当前系统全部 " + targetName(route.getTargetType())));
            messages.add("数据源：Neo4j " + graphType(route.getTargetType()));
        } else if ("diagnosis".equals(route.getTaskType())) {
            messages.add("下一步：查找候选入口并收集缺失参数");
        } else if ("trace".equals(route.getTaskType())) {
            messages.add("下一步：定位目标方法并查询调用链");
        } else {
            messages.add("下一步：返回候选实体");
        }
        return messages;
    }

    public AnalysisEvent event(String conversationId, AnalysisStage stage, String message, Map<String, Object> payload) {
        // 当前只构造并打印事件；后续可以在这里统一落库或推送到前端 SSE。
        AnalysisEvent event = new AnalysisEvent();
        event.setConversationId(conversationId);
        event.setStage(stage);
        event.setMessage(message);
        if (payload != null) {
            event.setPayload(payload);
        }
        log.info("analysisEvent stage={} conversationId={} message={}", stage, conversationId, message);
        return event;
    }

    private String taskName(String taskType, String targetType) {
        if ("inventory".equals(taskType) && "endpoint".equals(targetType)) return "接口盘点";
        if ("inventory".equals(taskType)) return "清单盘点";
        if ("diagnosis".equals(taskType)) return "故障诊断";
        if ("trace".equals(taskType)) return "链路追踪";
        if ("impact".equals(taskType)) return "影响面分析";
        if ("explain".equals(taskType)) return "代码解释";
        return "实体查找";
    }

    private String targetName(String targetType) {
        if ("endpoint".equals(targetType)) return "Endpoint";
        if ("config".equals(targetType)) return "ConfigKey";
        if ("table".equals(targetType)) return "Table";
        if ("external_call".equals(targetType)) return "ExternalCall";
        if ("method".equals(targetType)) return "Method";
        if ("class".equals(targetType)) return "Class";
        return "Unknown";
    }

    private String graphType(String targetType) {
        return targetName(targetType);
    }
}
