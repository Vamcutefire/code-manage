package org.example.smartcustomer.service;

import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.chain.CapabilityChain;
import org.example.smartcustomer.service.analysis.chain.CapabilityChainDispatcher;
import org.example.smartcustomer.service.analysis.chain.ChainContext;
import org.example.smartcustomer.service.analysis.chain.ChainResult;
import org.example.smartcustomer.service.analysis.chain.ChainStatus;
import org.example.smartcustomer.service.analysis.chain.code.CodeUnderstandingChain;
import org.example.smartcustomer.service.analysis.chain.impact.ImpactAnalysisChain;
import org.example.smartcustomer.service.analysis.chain.incident.IncidentDiagnosisChain;
import org.example.smartcustomer.service.analysis.chain.inventory.InventoryChain;
import org.example.smartcustomer.service.analysis.chain.knowledge.KnowledgeManagementChain;
import org.example.smartcustomer.service.analysis.chain.requirement.RequirementAssessmentChain;
import org.example.smartcustomer.service.analysis.code.CodeMatchService;
import org.example.smartcustomer.service.analysis.entrypoint.BusinessDomainEndpointInventoryService;
import org.example.smartcustomer.service.analysis.entrypoint.EndpointInventoryService;
import org.example.smartcustomer.service.analysis.entrypoint.EntryPointCandidateService;
import org.example.smartcustomer.service.analysis.entrypoint.GraphNodeInventoryService;
import org.example.smartcustomer.service.analysis.entrypoint.IntentEntryPointMatcher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * 分析任务分发兼容入口。
 *
 * 负责：
 * - 处理“需要澄清/需要用户确认功能方向”的通用前置状态。
 * - 把已经识别出的 QuestionRoute 交给对应的一级功能服务链。
 *
 * 不负责：
 * - 直接查询 endpoint、配置项、调用链或向量库。
 * - 直接维护意图识别规则。
 *
 * 这样 Controller 只需要面对一个入口，具体能力由 CapabilityChain 扩展：
 * inventory、incident_diagnosis、code_understanding、impact_analysis 等都可以独立演进。
 */
@Service
@Slf4j
public class AnalysisTaskDispatcher {

    private final CapabilityChainDispatcher chainDispatcher;

    public AnalysisTaskDispatcher(KnowledgeGraphQueryService kgQueryService,
                                  KnowledgeManagementService kmService) {
        EndpointInventoryService endpointInventoryService = new EndpointInventoryService(kgQueryService);
        BusinessDomainEndpointInventoryService businessDomainEndpointInventoryService = new BusinessDomainEndpointInventoryService(
            endpointInventoryService,
            new EntryPointCandidateService(new IntentEntryPointMatcher(kmService)));
        GraphNodeInventoryService graphNodeInventoryService = new GraphNodeInventoryService(kgQueryService);
        CodeMatchService codeMatchService = new CodeMatchService(kgQueryService, new EntityAliasResolver(kgQueryService));

        // 这个构造器主要给单测和旧的便利构造使用。Spring 运行时会走下面的 Bean 构造器。
        // 手工组装同一批服务链，保证测试路径和真实运行路径一致。
        List<CapabilityChain> chains = List.of(
            new InventoryChain(endpointInventoryService, businessDomainEndpointInventoryService, graphNodeInventoryService),
            new CodeUnderstandingChain(codeMatchService),
            new ImpactAnalysisChain(codeMatchService),
            new IncidentDiagnosisChain(),
            new RequirementAssessmentChain(),
            new KnowledgeManagementChain()
        );
        this.chainDispatcher = new CapabilityChainDispatcher(chains);
    }

    @Autowired
    public AnalysisTaskDispatcher(CapabilityChainDispatcher chainDispatcher) {
        this.chainDispatcher = chainDispatcher;
    }

    public InteractiveAnalysisService.EntryPointResult dispatch(String question, QuestionRoute route) {
        if ("clarification".equals(route.getMode()) || "capability_confirmation".equals(route.getMode())
            || "capability_selected".equals(route.getMode())
            || "ask_clarification".equals(route.getNextAction())
            || "ask_capability_confirmation".equals(route.getNextAction())) {
            log.info("任务分发 → 澄清模式 | mode={} nextAction={}", route.getMode(), route.getNextAction());
            return clarification(question, route);
        }

        normalizeCapability(route);
        log.info("任务分发 → capability={} taskType={} targetType={}", route.getCapability(), route.getTaskType(), route.getTargetType());
        ChainResult chainResult = chainDispatcher.dispatch(ChainContext.of(question, route));
        log.info("任务分发完成 | status={} | 返回 {} 个结果",
            chainResult.getStatus(),
            chainResult.getEntryPointResult() != null ? chainResult.getEntryPointResult().getEntryPoints().size() : 0);
        if (chainResult.getStatus() == ChainStatus.CONTINUE_LEGACY_ENTRY_SEARCH) {
            return continueLegacyEntrySearch(question, chainResult);
        }
        if (chainResult.getEntryPointResult() != null) {
            return chainResult.getEntryPointResult();
        }
        return fallbackResult(question, chainResult);
    }

    private InteractiveAnalysisService.EntryPointResult clarification(String question, QuestionRoute route) {
        InteractiveAnalysisService.EntryPointResult result = new InteractiveAnalysisService.EntryPointResult();
        result.setQuestion(question);
        result.setEntryPoints(List.of());
        result.setSharedUnknownFacts(List.of());
        List<String> questions = route.getClarificationQuestions() == null ? List.of() : route.getClarificationQuestions();
        result.setSummary(questions.isEmpty()
            ? "请补充要分析的接口、方法、业务域、报错信息或入参"
            : String.join("\n", questions));
        return result;
    }

    private InteractiveAnalysisService.EntryPointResult continueLegacyEntrySearch(String question, ChainResult chainResult) {
        InteractiveAnalysisService.EntryPointResult result = new InteractiveAnalysisService.EntryPointResult();
        result.setQuestion(question);
        result.setEntryPoints(List.of());
        result.setSharedUnknownFacts(List.of());
        result.setSummary(chainResult.getMessage() == null || chainResult.getMessage().isBlank()
            ? "需要继续查找候选入口"
            : chainResult.getMessage());
        return result;
    }

    private InteractiveAnalysisService.EntryPointResult fallbackResult(String question, ChainResult chainResult) {
        InteractiveAnalysisService.EntryPointResult result = new InteractiveAnalysisService.EntryPointResult();
        result.setQuestion(question);
        result.setEntryPoints(List.of());
        result.setSharedUnknownFacts(List.of());
        result.setSummary(chainResult == null || chainResult.getMessage() == null || chainResult.getMessage().isBlank()
            ? "当前功能链未返回可展示结果"
            : chainResult.getMessage());
        return result;
    }

    private void normalizeCapability(QuestionRoute route) {
        if (route == null || (route.getCapability() != null && !"unknown".equals(route.getCapability()))) {
            return;
        }
        // 兼容旧调用：历史代码只设置 taskType，不设置 capability。
        // 新架构以 capability 选择一级服务链，因此这里做一次最小映射。
        if ("inventory".equals(route.getTaskType())) {
            route.setCapability("inventory");
            route.setCapabilityLabel("接口/配置/表盘点");
        } else if ("diagnosis".equals(route.getTaskType())) {
            route.setCapability("incident_diagnosis");
            route.setCapabilityLabel("线上问题排查");
        } else if ("impact".equals(route.getTaskType())) {
            route.setCapability("impact_analysis");
            route.setCapabilityLabel("影响面分析");
        } else if ("trace".equals(route.getTaskType()) || "lookup".equals(route.getTaskType())
            || "explain".equals(route.getTaskType())) {
            route.setCapability("code_understanding");
            route.setCapabilityLabel("代码理解");
        }
    }
}
