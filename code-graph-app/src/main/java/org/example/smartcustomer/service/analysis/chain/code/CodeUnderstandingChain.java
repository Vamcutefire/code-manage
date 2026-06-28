package org.example.smartcustomer.service.analysis.chain.code;

import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.chain.CapabilityChain;
import org.example.smartcustomer.service.analysis.chain.ChainContext;
import org.example.smartcustomer.service.analysis.chain.ChainResult;
import org.example.smartcustomer.service.analysis.code.CodeMatchService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 代码理解服务链。
 *
 * 适用问题：
 * - 某个类/方法/接口是做什么的。
 * - 某个方法调用了谁、调用链是什么。
 * - 用户提供了短名，例如 AvApi.query，需要定位真实 Method label。
 *
 * 当前阶段先执行“实体定位”节点，返回候选实体给用户选择。
 * 用户选择后，深度分析仍走 /api/analyze/deep-stream。
 */
@Service
public class CodeUnderstandingChain implements CapabilityChain {
    private final CodeMatchService codeMatchService;

    public CodeUnderstandingChain(CodeMatchService codeMatchService) {
        this.codeMatchService = codeMatchService;
    }

    @Override
    public String capability() {
        return "code_understanding";
    }

    @Override
    public ChainResult run(ChainContext context) {
        QuestionRoute route = context.getRoute();
        List<InteractiveAnalysisService.EntryPoint> entries = new ArrayList<>();
        List<String> hints = route.getTargetHints() == null ? List.of() : route.getTargetHints();
        for (String hint : hints) {
            List<String> labels = codeMatchService.matchLabels(route.getTargetType(), hint, 10);
            for (String label : labels) {
                InteractiveAnalysisService.EntryPoint entry = new InteractiveAnalysisService.EntryPoint();
                entry.setMethodLabel(label);
                entry.setEntryPointType("method".equals(route.getTargetType()) ? "方法" : route.getTargetType());
                entry.setTitle(label);
                entry.setSource("代码理解链:图谱实体匹配");
                entries.add(entry);
            }
        }

        InteractiveAnalysisService.EntryPointResult result = new InteractiveAnalysisService.EntryPointResult();
        result.setQuestion(context.getQuestion());
        result.setEntryPoints(entries);
        result.setSharedUnknownFacts(List.of());
        result.setSummary(entries.isEmpty()
            ? "未找到明确代码实体，请补充类名、方法名、接口名或业务关键词"
            : String.format("找到 %d 个候选代码实体", entries.size()));
        return ChainResult.completed(result);
    }
}
