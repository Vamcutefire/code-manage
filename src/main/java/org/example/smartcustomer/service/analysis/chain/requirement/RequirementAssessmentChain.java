package org.example.smartcustomer.service.analysis.chain.requirement;

import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.chain.CapabilityChain;
import org.example.smartcustomer.service.analysis.chain.ChainContext;
import org.example.smartcustomer.service.analysis.chain.ChainResult;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 需求评估服务链。
 *
 * 需求评估的目标不是马上找一个入口方法，而是先把需求拆成可验证的问题：
 * 1. 需求目标：用户想新增、修改还是下线能力。
 * 2. 业务范围：影响哪个系统、业务域、接口、配置、表或外部依赖。
 * 3. 现状定位：从图谱和代码索引找到已经存在的实现点。
 * 4. 影响评估：分析改动路径、风险点、测试范围和验收标准。
 *
 * 当前 v1 先收集需求评估所需的关键事实；后续再把现状定位和影响评估拆成独立节点。
 */
@Service
public class RequirementAssessmentChain implements CapabilityChain {
    @Override
    public String capability() {
        return "requirement_assessment";
    }

    @Override
    public ChainResult run(ChainContext context) {
        QuestionRoute route = context.getRoute();
        List<String> questions = route.getClarificationQuestions() == null
            ? List.of()
            : route.getClarificationQuestions();

        InteractiveAnalysisService.EntryPointResult result = new InteractiveAnalysisService.EntryPointResult();
        result.setQuestion(context.getQuestion());
        result.setEntryPoints(List.of());
        result.setSharedUnknownFacts(List.of());
        result.setSummary(questions.isEmpty()
            ? "请补充需求目标、期望行为、影响系统或业务域、上下游约束，以及验收标准"
            : String.join("\n", questions));
        return ChainResult.waitingUser(result);
    }
}
