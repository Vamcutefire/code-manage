package org.example.smartcustomer.service.analysis.understanding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.service.analysis.QuestionUnderstandingResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/**
 * LLM 问题结构化理解服务。
 *
 * 负责把用户自然语言转换为固定 JSON 结构；不查询图谱、不执行任务。
 */
@Service
@Slf4j
public class QuestionUnderstandingService {
    private final DashScopeClient dashScopeClient;
    private final RouteSchemaValidator validator;
    private final RouteRepairService repairService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public QuestionUnderstandingService(DashScopeClient dashScopeClient) {
        this(dashScopeClient, new RouteSchemaValidator(), new RouteRepairService());
    }

    public QuestionUnderstandingService(DashScopeClient dashScopeClient,
                                        RouteSchemaValidator validator,
                                        RouteRepairService repairService) {
        this.dashScopeClient = dashScopeClient;
        this.validator = validator;
        this.repairService = repairService;
    }

    public QuestionUnderstandingResult understand(String question) {
        return understandByLlm(question);
    }

    public QuestionUnderstandingResult understandByLlm(String question) {
        if (dashScopeClient == null) {
            log.warn("问题理解跳过: DashScopeClient 未配置");
            return QuestionUnderstandingResult.unavailable("LLM 不可用：未配置问题理解客户端");
        }
        long start = System.currentTimeMillis();
        String firstOutput = "";
        try {
            firstOutput = dashScopeClient.chat(systemPrompt(), userPrompt(question));
            QuestionUnderstandingResult result = parseAndValidate(firstOutput);
            log.info("问题理解完成 | 耗时: {}ms | taskType={} targetType={} confidence={} | 问题: {}",
                System.currentTimeMillis() - start, result.getTaskType(), result.getTargetType(),
                result.getConfidence(), question);
            return result;
        } catch (Exception firstError) {
            log.warn("问题理解首次失败 ({}ms)，尝试修复: {}", System.currentTimeMillis() - start, firstError.getMessage());
            try {
                long repairStart = System.currentTimeMillis();
                String repaired = repairService.repair(dashScopeClient, question, firstOutput, firstError.getMessage());
                QuestionUnderstandingResult result = parseAndValidate(repaired);
                log.info("问题理解修复成功 | 修复耗时: {}ms | 总耗时: {}ms | taskType={}",
                    System.currentTimeMillis() - repairStart, System.currentTimeMillis() - start, result.getTaskType());
                return result;
            } catch (Exception secondError) {
                log.error("问题理解失败 | 总耗时: {}ms | 错误: {}", System.currentTimeMillis() - start, secondError.getMessage());
                return QuestionUnderstandingResult.unavailable("LLM 理解失败：" + secondError.getMessage());
            }
        }
    }

    private QuestionUnderstandingResult parseAndValidate(String raw) throws Exception {
        JsonNode node = objectMapper.readTree(extractJson(raw));
        QuestionUnderstandingResult result = new QuestionUnderstandingResult();
        result.setTaskType(text(node, "taskType", "unknown"));
        result.setTargetType(text(node, "targetType", "unknown"));
        result.setBusinessTerms(list(node, "businessTerms"));
        result.setEntityHints(list(node, "entityHints"));
        result.setPossibleActions(list(node, "possibleActions"));
        result.setPossibleTarget(text(node, "possibleTarget", ""));
        result.setScope(text(node, "scope", "system"));
        result.setConfidence(node.path("confidence").asDouble(0.0));
        result.setNeedsClarification(node.path("needsClarification").asBoolean(false));
        result.setClarificationQuestions(list(node, "clarificationQuestions"));
        result.setReasons(list(node, "reasons"));
        validator.validate(result);
        return result;
    }

    private String extractJson(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceFirst("^```(?:json)?", "").replaceFirst("```$", "").trim();
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end >= start) {
            return text.substring(start, end + 1);
        }
        return text;
    }

    private String text(JsonNode node, String field, String fallback) {
        String value = node.path(field).asText(fallback);
        return value == null || value.isBlank() ? fallback : value;
    }

    private List<String> list(JsonNode node, String field) {
        List<String> values = new ArrayList<>();
        JsonNode array = node.path(field);
        if (!array.isArray()) {
            return values;
        }
        for (JsonNode item : array) {
            String value = item.asText("");
            if (!value.isBlank() && !values.contains(value)) {
                values.add(value);
            }
        }
        return values;
    }

    private String systemPrompt() {
        return "你是企业代码智能分析系统的问题理解器。只输出 JSON，不输出解释。"
            + "不要枚举事实，不要猜接口清单，只抽取用户意图和线索。";
    }

    private String userPrompt(String question) {
        return "请把用户问题转换为 JSON：\n"
            + "{\n"
            + "  \"taskType\":\"inventory|diagnosis|trace|explain|impact|lookup|unknown\",\n"
            + "  \"targetType\":\"endpoint|method|class|config|table|external_call|system|unknown\",\n"
            + "  \"businessTerms\":[],\n"
            + "  \"entityHints\":[],\n"
            + "  \"possibleActions\":[],\n"
            + "  \"possibleTarget\":\"\",\n"
            + "  \"scope\":\"all|system|business_domain|selected_target\",\n"
            + "  \"confidence\":0.0,\n"
            + "  \"needsClarification\":false,\n"
            + "  \"clarificationQuestions\":[],\n"
            + "  \"reasons\":[]\n"
            + "}\n用户问题：" + (question == null ? "" : question);
    }

}
