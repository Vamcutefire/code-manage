package org.example.smartcustomer.service.analysis.chain.impact;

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
 * 影响面分析服务链。
 *
 * 这个功能方向关注“某个接口、方法、配置、表或外部调用变化后会影响谁”。
 * 影响面分析不能只靠语义相似度，否则容易漏掉真实调用方；它应当按下面的节点继续扩展：
 * 1. 目标定位节点：把用户输入的短名、接口名、配置名映射成图谱实体。
 * 2. 反向依赖节点：从目标实体反查 callers、config usage、table usage、external usage。
 * 3. 风险汇总节点：把直接影响和间接影响分层展示给用户。
 *
 * 当前 v1 先完成目标定位，让用户确认目标后再进入深度链路分析。
 */
@Service
public class ImpactAnalysisChain implements CapabilityChain {
    private final CodeMatchService codeMatchService;

    public ImpactAnalysisChain(CodeMatchService codeMatchService) {
        this.codeMatchService = codeMatchService;
    }

    @Override
    public String capability() {
        return "impact_analysis";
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
                entry.setSource("影响面分析链:图谱实体匹配");
                entries.add(entry);
            }
        }

        InteractiveAnalysisService.EntryPointResult result = new InteractiveAnalysisService.EntryPointResult();
        result.setQuestion(context.getQuestion());
        result.setEntryPoints(entries);
        result.setSharedUnknownFacts(List.of());
        result.setSummary(entries.isEmpty()
            ? "未找到明确影响面目标，请补充接口、方法、配置项、表名或外部调用名"
            : String.format("找到 %d 个影响面分析目标，请先确认要分析的对象", entries.size()));
        return ChainResult.completed(result);
    }
}
