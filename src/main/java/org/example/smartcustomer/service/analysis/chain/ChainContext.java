package org.example.smartcustomer.service.analysis.chain;

import lombok.Data;
import org.example.smartcustomer.service.analysis.QuestionRoute;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单次智能对话在服务链内部传递的上下文。
 *
 * 这个对象的目标是替代“方法参数越传越多”的写法：
 * - conversationId/question/route 是每条链都需要的基础信息。
 * - selectedCapability 表示用户已经确认的大功能方向。
 * - facts 存用户提交的入参、日志、配置等事实。
 * - attributes 存链内节点之间的临时结果，例如候选实体、调用链、风险项。
 *
 * 注意：ChainContext 不直接持久化，持久化由会话服务、trace 服务或具体业务服务负责。
 */
@Data
public class ChainContext {
    private String conversationId;
    private String question;
    private String selectedCapability;
    private QuestionRoute route;
    private Map<String, String> facts = new LinkedHashMap<>();
    private Map<String, Object> attributes = new LinkedHashMap<>();

    public static ChainContext of(String question, QuestionRoute route) {
        ChainContext context = new ChainContext();
        context.setQuestion(question);
        context.setRoute(route);
        context.setSelectedCapability(route == null ? null : route.getCapability());
        return context;
    }
}
