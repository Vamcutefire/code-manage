package org.example.smartcustomer.service;

import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.dialog.AnalysisEventLogService;
import org.example.smartcustomer.service.analysis.routing.EvidenceGroundingService;
import org.example.smartcustomer.service.analysis.routing.AnalysisTaskRouter;
import org.example.smartcustomer.service.analysis.routing.RouteDecisionService;
import org.example.smartcustomer.service.analysis.understanding.QuestionUnderstandingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 问题路由兼容入口。
 *
 * 负责：
 * - 保持 Controller 对 QuestionRouterService 的调用方式不变。
 * - 委托新的 AnalysisTaskRouter 和 AnalysisEventLogService 完成实际工作。
 * - 避免 Controller、InteractiveAnalysisService 直接依赖更细粒度的路由实现。
 *
 * 不负责：
 * - 直接维护意图规则、业务范围识别或状态消息拼装细节。
 * - 查询候选入口、读取源码或调用 LLM。
 */
@Service
public class QuestionRouterService {

    private final AnalysisTaskRouter analysisTaskRouter;
    private final AnalysisEventLogService analysisEventLogService;

    public QuestionRouterService(KnowledgeGraphQueryService kgQueryService,
                                 KnowledgeManagementService kmService) {
        this(new AnalysisTaskRouter(
                new QuestionUnderstandingService(null),
                new EvidenceGroundingService(kgQueryService, kmService),
                new RouteDecisionService()),
            new AnalysisEventLogService());
    }

    @Autowired
    public QuestionRouterService(AnalysisTaskRouter analysisTaskRouter,
                                 AnalysisEventLogService analysisEventLogService) {
        this.analysisTaskRouter = analysisTaskRouter;
        this.analysisEventLogService = analysisEventLogService;
    }

    public QuestionRoute route(String question) {
        // 真实路由逻辑在 AnalysisTaskRouter；这里仅作为 HTTP 层和分析层之间的门面。
        return analysisTaskRouter.route(question);
    }

    public QuestionRoute route(String question, String selectedCapability) {
        return analysisTaskRouter.route(question, selectedCapability);
    }

    public List<String> statusMessages(QuestionRoute route) {
        // 状态消息统一交给 AnalysisEventLogService，避免散落在 Controller 和业务服务里。
        return analysisEventLogService.routeStatusMessages(route);
    }
}
