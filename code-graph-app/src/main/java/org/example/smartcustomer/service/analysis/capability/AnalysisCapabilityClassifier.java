package org.example.smartcustomer.service.analysis.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.service.analysis.trace.AnalysisTraceService;
import org.springframework.stereotype.Service;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

@Service
@Slf4j
public class AnalysisCapabilityClassifier {
    private static final Set<String> CAPABILITIES = Set.of(
        "incident_diagnosis",
        "requirement_assessment",
        "code_understanding",
        "inventory",
        "impact_analysis",
        "knowledge_management",
        "unknown"
    );

    private final DashScopeClient dashScopeClient;
    private final AnalysisTraceService analysisTraceService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AnalysisCapabilityClassifier(DashScopeClient dashScopeClient,
                                        AnalysisTraceService analysisTraceService) {
        this.dashScopeClient = dashScopeClient;
        this.analysisTraceService = analysisTraceService;
    }

    public AnalysisCapabilityRoute classify(String question, String selectedCapability) {
        if (selectedCapability != null && CAPABILITIES.contains(selectedCapability)) {
            AnalysisCapabilityRoute route = new AnalysisCapabilityRoute();
            route.setCapability(selectedCapability);
            route.setLabel(label(selectedCapability));
            route.setConfidence(1.0);
            route.setReason("用户已确认功能方向");
            route.setNeedsUserConfirmation(false);
            trace("CAPABILITY_CONFIRMED", "用户确认功能域",
                route.getLabel(), "User Selection");
            return route;
        }

        AnalysisCapabilityRoute route;
        long start = System.currentTimeMillis();
        try {
            String output = dashScopeClient.chat(systemPrompt(), userPrompt(question));
            route = parse(output);
            log.info("功能域分类完成 | 耗时: {}ms | capability={} confidence={} | 问题: {}",
                System.currentTimeMillis() - start, route.getCapability(),
                Math.round(route.getConfidence() * 100) + "%", question);
            trace("CAPABILITY_CLASSIFY", "识别大功能域",
                route.getLabel() + "，置信度 " + Math.round(route.getConfidence() * 100) + "%", "LLM");
        } catch (Exception e) {
            route = fallback(question);
            log.warn("功能域分类降级 | 耗时: {}ms | 原因: {} | fallback: {}",
                System.currentTimeMillis() - start, e.getMessage(), route.getLabel());
            trace("CAPABILITY_CLASSIFY_FALLBACK", "功能域识别降级",
                "LLM 不可用，使用保守候选：" + route.getLabel(), "Keyword Heuristic");
        }

        normalize(route);
        route.setNeedsUserConfirmation(shouldConfirm(route));
        if (route.isNeedsUserConfirmation()) {
            trace("CAPABILITY_CONFIRMATION_REQUIRED", "需要确认功能方向",
                "推荐：" + route.getLabel(), "Capability Router");
        }
        return route;
    }

    private AnalysisCapabilityRoute parse(String raw) throws Exception {
        JsonNode node = objectMapper.readTree(extractJson(raw));
        AnalysisCapabilityRoute route = new AnalysisCapabilityRoute();
        route.setCapability(text(node, "capability", "unknown"));
        route.setLabel(label(route.getCapability()));
        route.setConfidence(node.path("confidence").asDouble(0.0));
        route.setReason(text(node, "reason", ""));
        JsonNode alternatives = node.path("alternatives");
        if (alternatives.isArray()) {
            for (JsonNode item : alternatives) {
                AnalysisCapabilityOption option = new AnalysisCapabilityOption();
                option.setCapability(text(item, "capability", "unknown"));
                option.setLabel(label(option.getCapability()));
                option.setConfidence(item.path("confidence").asDouble(0.0));
                option.setReason(text(item, "reason", ""));
                route.getAlternatives().add(option);
            }
        }
        return route;
    }

    private void normalize(AnalysisCapabilityRoute route) {
        if (!CAPABILITIES.contains(route.getCapability())) {
            route.setCapability("unknown");
        }
        route.setLabel(label(route.getCapability()));
        if (route.getAlternatives().stream().noneMatch(o -> route.getCapability().equals(o.getCapability()))) {
            AnalysisCapabilityOption top = new AnalysisCapabilityOption();
            top.setCapability(route.getCapability());
            top.setLabel(route.getLabel());
            top.setConfidence(route.getConfidence());
            top.setReason(route.getReason());
            route.getAlternatives().add(0, top);
        }
        route.getAlternatives().removeIf(o -> !CAPABILITIES.contains(o.getCapability()));
        route.getAlternatives().removeIf(o -> "unknown".equals(o.getCapability()));
        if ("unknown".equals(route.getCapability()) || route.getAlternatives().isEmpty()) {
            route.setAlternatives(defaultOptions());
        }
        route.getAlternatives().sort(Comparator.comparingDouble(AnalysisCapabilityOption::getConfidence).reversed());
    }

    private boolean shouldConfirm(AnalysisCapabilityRoute route) {
        if ("unknown".equals(route.getCapability())) {
            return true;
        }
        // 有多个候选时，看 top1 与 top2 的差距：
        // - 差距足够大（>= 0.18）：LLM 有明确倾向，直接采用，不要求确认
        // - 差距不够大：真正模棱两可，需要用户确认
        if (route.getAlternatives().size() >= 2) {
            double first = route.getAlternatives().get(0).getConfidence();
            double second = route.getAlternatives().get(1).getConfidence();
            return first - second < 0.18;
        }
        // 只有一个候选：置信度极低才需要确认
        return route.getConfidence() < 0.5;
    }

    private AnalysisCapabilityRoute fallback(String question) {
        String text = question == null ? "" : question;
        List<AnalysisCapabilityOption> options = new ArrayList<>();
        add(options, "incident_diagnosis", score(text, "无数据", "没数据", "报错", "失败", "超时", "异常", "原因"), "包含故障或异常描述");
        add(options, "requirement_assessment", score(text, "需求", "支持", "新增", "改造", "评估", "风险", "工作量"), "包含需求/评估表达");
        add(options, "inventory", score(text, "有哪些", "所有", "列表", "盘点", "列出", "接口", "配置", "表"), "包含清单盘点表达");
        add(options, "impact_analysis", score(text, "影响", "依赖", "改了", "风险"), "包含影响范围表达");
        add(options, "code_understanding", score(text, "调用链", "调用了谁", "是什么", "干什么", "方法", "类"), "包含代码理解表达");
        add(options, "knowledge_management", score(text, "导入", "知识图谱", "词典", "知识库", "系统管理"), "包含知识库管理表达");
        options.sort(Comparator.comparingDouble(AnalysisCapabilityOption::getConfidence).reversed());

        AnalysisCapabilityRoute route = new AnalysisCapabilityRoute();
        AnalysisCapabilityOption top = options.isEmpty() ? null : options.get(0);
        if (top == null || top.getConfidence() <= 0.0) {
            route.setCapability("unknown");
            route.setLabel(label("unknown"));
            route.setConfidence(0.2);
            route.setReason("无法确定功能方向");
            route.setAlternatives(defaultOptions());
        } else {
            route.setCapability(top.getCapability());
            route.setLabel(top.getLabel());
            route.setConfidence(top.getConfidence());
            route.setReason(top.getReason());
            route.setAlternatives(options.subList(0, Math.min(3, options.size())));
        }
        return route;
    }

    private List<AnalysisCapabilityOption> defaultOptions() {
        List<AnalysisCapabilityOption> options = new ArrayList<>();
        add(options, "incident_diagnosis", 0.5, "排查线上无数据、报错、异常、超时等问题");
        add(options, "requirement_assessment", 0.5, "评估新需求、改造范围、风险和工作量");
        add(options, "code_understanding", 0.5, "理解类、方法、接口、调用链和上下游");
        add(options, "inventory", 0.5, "盘点接口、配置、数据表或外部调用");
        add(options, "impact_analysis", 0.5, "分析改动会影响哪些链路或对象");
        add(options, "knowledge_management", 0.5, "导入系统、维护知识图谱或业务词典");
        return options;
    }

    private double score(String text, String... tokens) {
        int hits = 0;
        for (String token : tokens) {
            if (text.contains(token)) hits++;
        }
        return hits == 0 ? 0.0 : Math.min(0.82, 0.45 + hits * 0.12);
    }

    private void add(List<AnalysisCapabilityOption> options, String capability, double confidence, String reason) {
        AnalysisCapabilityOption option = new AnalysisCapabilityOption();
        option.setCapability(capability);
        option.setLabel(label(capability));
        option.setConfidence(confidence);
        option.setReason(reason);
        options.add(option);
    }

    private String systemPrompt() {
        return "你是企业技术支持系统的功能域识别器。只输出 JSON。"
            + "只能从有限功能中选择，不要执行分析。";
    }

    private String userPrompt(String question) {
        return "请识别用户问题最适合进入哪个大功能域。只允许以下 capability：\n"
            + "- incident_diagnosis: 线上问题排查，无数据、报错、失败、异常、结果不对\n"
            + "- requirement_assessment: 需求分析/需求评估，新功能、改造、风险、工作量\n"
            + "- code_understanding: 代码理解，方法/类/接口做什么、调用链、上下游\n"
            + "- inventory: 接口/配置/表/外部调用清单盘点\n"
            + "- impact_analysis: 影响面分析，改动影响谁、谁依赖、风险链路\n"
            + "- knowledge_management: 系统导入、知识图谱、词典、知识库管理\n"
            + "- unknown: 无法判断\n\n"
            + "输出 JSON：{\"capability\":\"...\",\"confidence\":0.0,\"reason\":\"...\","
            + "\"alternatives\":[{\"capability\":\"...\",\"confidence\":0.0,\"reason\":\"...\"}]}\n"
            + "用户问题：" + (question == null ? "" : question);
    }

    private String extractJson(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceFirst("^```(?:json)?", "").replaceFirst("```$", "").trim();
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        return start >= 0 && end >= start ? text.substring(start, end + 1) : text;
    }

    private String text(JsonNode node, String field, String fallback) {
        String value = node.path(field).asText(fallback);
        return value == null || value.isBlank() ? fallback : value;
    }

    public String label(String capability) {
        if ("incident_diagnosis".equals(capability)) return "线上问题排查";
        if ("requirement_assessment".equals(capability)) return "需求分析/需求评估";
        if ("code_understanding".equals(capability)) return "代码理解";
        if ("inventory".equals(capability)) return "接口/配置/表盘点";
        if ("impact_analysis".equals(capability)) return "影响面分析";
        if ("knowledge_management".equals(capability)) return "知识库/系统管理";
        return "不确定";
    }

    private void trace(String stage, String title, String detail, String dataSource) {
        if (analysisTraceService != null) {
            analysisTraceService.recordStep(stage, title, detail, dataSource);
        }
    }
}
