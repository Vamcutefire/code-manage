package org.example.smartcustomer.service.analysis.routing;

import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.QuestionUnderstandingResult;
import org.example.smartcustomer.service.analysis.capability.AnalysisCapabilityClassifier;
import org.example.smartcustomer.service.analysis.capability.AnalysisCapabilityRoute;
import org.example.smartcustomer.service.analysis.trace.AnalysisTraceService;
import org.example.smartcustomer.service.analysis.understanding.QuestionMemoryDriftChecker;
import org.example.smartcustomer.service.analysis.understanding.QuestionMemoryRecord;
import org.example.smartcustomer.service.analysis.understanding.QuestionMemoryService;
import org.example.smartcustomer.service.analysis.understanding.QuestionUnderstandingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 智能对话任务路由服务。
 *
 * 负责：
 * - 将意图证据组装成 QuestionRoute。
 * - 计算任务类型、目标类型、范围、置信度和下一步动作。
 *
 * 不负责：
 * - 查询具体 endpoint、读取代码或调用 LLM。
 * - 生成前端展示文案。
 *
 * 输入：
 * - 用户自然语言问题。
 *
 * 输出：
 * - QuestionRoute。
 */
@Service
@Slf4j
public class AnalysisTaskRouter {

    private final QuestionUnderstandingService questionUnderstandingService;
    private final EvidenceGroundingService evidenceGroundingService;
    private final RouteDecisionService routeDecisionService;
    private final AnalysisCapabilityClassifier capabilityClassifier;
    private final QuestionMemoryService questionMemoryService;
    private final QuestionMemoryDriftChecker questionMemoryDriftChecker;
    private final AnalysisTraceService analysisTraceService;

    @Autowired
    public AnalysisTaskRouter(QuestionUnderstandingService questionUnderstandingService,
                              EvidenceGroundingService evidenceGroundingService,
                              RouteDecisionService routeDecisionService,
                              AnalysisCapabilityClassifier capabilityClassifier,
                              QuestionMemoryService questionMemoryService,
                              QuestionMemoryDriftChecker questionMemoryDriftChecker,
                              AnalysisTraceService analysisTraceService) {
        this.questionUnderstandingService = questionUnderstandingService;
        this.evidenceGroundingService = evidenceGroundingService;
        this.routeDecisionService = routeDecisionService;
        this.capabilityClassifier = capabilityClassifier;
        this.questionMemoryService = questionMemoryService;
        this.questionMemoryDriftChecker = questionMemoryDriftChecker;
        this.analysisTraceService = analysisTraceService;
    }

    public AnalysisTaskRouter(QuestionUnderstandingService questionUnderstandingService,
                              EvidenceGroundingService evidenceGroundingService,
                              RouteDecisionService routeDecisionService) {
        this.questionUnderstandingService = questionUnderstandingService;
        this.evidenceGroundingService = evidenceGroundingService;
        this.routeDecisionService = routeDecisionService;
        this.capabilityClassifier = null;
        this.questionMemoryService = null;
        this.questionMemoryDriftChecker = null;
        this.analysisTraceService = null;
    }

    public QuestionRoute route(String question) {
        return route(question, null);
    }

    public QuestionRoute route(String question, String selectedCapability) {
        long totalStart = System.currentTimeMillis();
        if (questionUnderstandingService != null && evidenceGroundingService != null && routeDecisionService != null) {
            // 步骤2先执行：问题记忆检索（embed ~2s）
            long memStart = System.currentTimeMillis();
            QuestionMemoryService.LookupResult memoryLookup = questionMemoryService == null
                ? null : questionMemoryService.lookup(question);
            long memTime = System.currentTimeMillis() - memStart;

            boolean reusedMemory = memoryLookup != null && memoryLookup.hasHit();

            if (reusedMemory) {
                // 记忆命中：跳过 LLM 功能域分类和问题理解，直接复用
                log.info("路由完成 [记忆命中] | 问题记忆: {}ms | 总耗时: {}ms | 问题: {}",
                    memTime, System.currentTimeMillis() - totalStart, question);
                QuestionUnderstandingResult understanding = questionMemoryService.toUnderstanding(memoryLookup.getHit());
                EvidenceGroundingService.GroundedEvidence evidence = evidenceGroundingService.ground(question, understanding);
                QuestionRoute route = routeDecisionService.decide(question, understanding, evidence);

                // 从记忆中恢复 capability
                AnalysisCapabilityRoute capabilityRoute = restoreCapabilityFromMemory(memoryLookup.getHit(), selectedCapability);
                applyCapability(route, capabilityRoute);

                if (questionMemoryDriftChecker != null && analysisTraceService != null) {
                    questionMemoryDriftChecker.checkAsync(analysisTraceService.currentConversationId(), question,
                        memoryLookup.getHit().getRoute());
                }
                return route;
            }

            // 记忆未命中：步骤1（capability分类）和步骤3（问题理解）并行
            log.info("路由开始 [记忆未命中] | 问题记忆: {}ms | 问题: {}", memTime, question);
            long llmStart = System.currentTimeMillis();
            AnalysisCapabilityClassifier classifier = capabilityClassifier;
            CompletableFuture<AnalysisCapabilityRoute> capabilityFuture = (classifier == null)
                ? CompletableFuture.completedFuture(defaultCapability(selectedCapability))
                : CompletableFuture.supplyAsync(() -> classifier.classify(question, selectedCapability));

            CompletableFuture<QuestionUnderstandingResult> understandingFuture =
                CompletableFuture.supplyAsync(() -> questionUnderstandingService.understandByLlm(question));

            // 等待两个并行任务都完成
            AnalysisCapabilityRoute capabilityRoute;
            QuestionUnderstandingResult understanding;
            try {
                capabilityRoute = capabilityFuture.get(60, TimeUnit.SECONDS);
                understanding = understandingFuture.get(60, TimeUnit.SECONDS);
            } catch (Exception e) {
                // 降级：如果一个失败，尝试用另一个的结果
                log.warn("并行 LLM 调用异常，尝试降级: {}", e.getMessage());
                try {
                    capabilityRoute = capabilityFuture.getNow(defaultCapability(selectedCapability));
                } catch (Exception ignored) {
                    capabilityRoute = defaultCapability(selectedCapability);
                }
                try {
                    understanding = understandingFuture.getNow(QuestionUnderstandingResult.unavailable("LLM 理解失败"));
                } catch (Exception ignored) {
                    understanding = QuestionUnderstandingResult.unavailable("LLM 理解失败");
                }
            }
            long llmTime = System.currentTimeMillis() - llmStart;
            log.info("并行 LLM 完成 | capability: {} | understanding: {} | 耗时: {}ms",
                capabilityRoute.getCapability(), understanding.getTaskType(), llmTime);

            if (capabilityRoute.isNeedsUserConfirmation()) {
                log.info("路由完成 [需确认功能域] | 总耗时: {}ms", System.currentTimeMillis() - totalStart);
                return capabilityConfirmationRoute(capabilityRoute);
            }

            long groundStart = System.currentTimeMillis();
            EvidenceGroundingService.GroundedEvidence evidence = evidenceGroundingService.ground(question, understanding);
            QuestionRoute route = routeDecisionService.decide(question, understanding, evidence);
            applyCapability(route, capabilityRoute);
            applyCapabilityConstraints(route, capabilityRoute);
            long groundTime = System.currentTimeMillis() - groundStart;

            if (questionMemoryService != null && memoryLookup != null) {
                questionMemoryService.remember(question, memoryLookup.getNormalizedQuestion(), route);
            }
            log.info("路由完成 [LLM+证据] | 问题记忆: {}ms | LLM并行: {}ms | 证据落地: {}ms | 总耗时: {}ms | taskType={} targetType={} scope={}",
                memTime, llmTime, groundTime, System.currentTimeMillis() - totalStart,
                route.getTaskType(), route.getTargetType(), route.getScope());
            return route;
        }
        throw new IllegalStateException("AnalysisTaskRouter 未配置最新问题理解链路");
    }

    /** 从问题记忆中恢复 capability 信息 */
    private AnalysisCapabilityRoute restoreCapabilityFromMemory(QuestionMemoryRecord hit,
                                                                 String selectedCapability) {
        QuestionRoute memoryRoute = hit.getRoute();
        AnalysisCapabilityRoute capabilityRoute = new AnalysisCapabilityRoute();
        if (memoryRoute != null && memoryRoute.getCapability() != null) {
            capabilityRoute.setCapability(memoryRoute.getCapability());
            capabilityRoute.setLabel(memoryRoute.getCapabilityLabel());
            capabilityRoute.setConfidence(memoryRoute.getCapabilityConfidence());
            capabilityRoute.setNeedsUserConfirmation(false);
            capabilityRoute.setReason("复用历史功能域识别");
        } else {
            capabilityRoute = defaultCapability(selectedCapability);
        }
        return capabilityRoute;
    }

    private QuestionRoute capabilityConfirmationRoute(AnalysisCapabilityRoute capabilityRoute) {
        QuestionRoute route = new QuestionRoute();
        applyCapability(route, capabilityRoute);
        route.setMode("capability_confirmation");
        route.setNeedsClarification(true);
        route.setNeedsCapabilityConfirmation(true);
        route.setNextAction("ask_capability_confirmation");
        route.setConfidence(capabilityRoute.getConfidence());
        route.getReasons().add(capabilityRoute.getReason());
        route.getClarificationQuestions().add("请选择这次要进入的功能方向。");
        for (org.example.smartcustomer.service.analysis.capability.AnalysisCapabilityOption option
            : capabilityRoute.getAlternatives()) {
            route.getCandidateTasks().add(option.getLabel());
        }
        return route;
    }

    private void applyCapability(QuestionRoute route, AnalysisCapabilityRoute capabilityRoute) {
        if (capabilityRoute == null) {
            return;
        }
        route.setCapability(capabilityRoute.getCapability());
        route.setCapabilityLabel(capabilityRoute.getLabel());
        route.setCapabilityConfidence(capabilityRoute.getConfidence());
        route.setCapabilityOptions(capabilityRoute.getAlternatives());
        route.getReasons().add("功能方向：" + capabilityRoute.getLabel());
    }

    private void applyCapabilityConstraints(QuestionRoute route, AnalysisCapabilityRoute capabilityRoute) {
        if (capabilityRoute == null) {
            return;
        }
        String capability = capabilityRoute.getCapability();
        if ("incident_diagnosis".equals(capability)) {
            route.setTaskType("diagnosis");
            route.setNextAction("return_candidates");
            if ("unknown".equals(route.getTargetType())) {
                route.setTargetType("endpoint");
            }
        } else if ("inventory".equals(capability)) {
            route.setTaskType("inventory");
            route.setNextAction("return_inventory");
            if ("unknown".equals(route.getTargetType())) {
                route.setTargetType("endpoint");
            }
        } else if ("impact_analysis".equals(capability)) {
            route.setTaskType("impact");
            route.setNextAction("return_candidates");
            if ("unknown".equals(route.getTargetType())) {
                route.setTargetType("method");
            }
        } else if ("requirement_assessment".equals(capability)) {
            route.setMode("capability_selected");
            route.setNeedsClarification(true);
            route.setNextAction("ask_missing_facts");
            route.getClarificationQuestions().add("请补充需求目标、期望行为、影响系统、上下游调用方和验收标准。");
        } else if ("knowledge_management".equals(capability)) {
            route.setMode("capability_selected");
            route.setNeedsClarification(true);
            route.setNextAction("ask_missing_facts");
            route.getClarificationQuestions().add("请说明要导入/维护的系统、知识图谱文件、业务词典或配置项。");
        }
    }

    private AnalysisCapabilityRoute defaultCapability(String selectedCapability) {
        AnalysisCapabilityRoute route = new AnalysisCapabilityRoute();
        route.setCapability(selectedCapability == null || selectedCapability.isBlank() ? "unknown" : selectedCapability);
        route.setLabel(route.getCapability());
        route.setConfidence(selectedCapability == null ? 0.0 : 1.0);
        route.setNeedsUserConfirmation(selectedCapability == null);
        return route;
    }
}
