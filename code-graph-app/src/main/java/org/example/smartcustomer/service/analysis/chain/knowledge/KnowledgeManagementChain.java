package org.example.smartcustomer.service.analysis.chain.knowledge;

import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.chain.CapabilityChain;
import org.example.smartcustomer.service.analysis.chain.ChainContext;
import org.example.smartcustomer.service.analysis.chain.ChainResult;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 知识库管理服务链。
 *
 * 这个功能方向面向“导入、更新、维护知识图谱/向量库/业务词典”等管理动作。
 * 它和代码分析不同：用户问的是知识资产怎么维护，而不是某段代码为什么这样运行。
 *
 * 当前先返回需要补充的管理动作信息；后续可继续拆成：
 * - 导入计划节点：判断导入源、系统名、版本、是否清空旧数据。
 * - 质量检查节点：检查 endpoint、method、call、config、table 等事实是否完整。
 * - 重建执行节点：触发知识图谱和向量索引重建。
 */
@Service
public class KnowledgeManagementChain implements CapabilityChain {
    @Override
    public String capability() {
        return "knowledge_management";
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
            ? "请说明要导入或维护的系统、知识图谱文件位置、是否清空旧数据，以及是否包含业务词典/配置项"
            : String.join("\n", questions));
        return ChainResult.waitingUser(result);
    }
}
