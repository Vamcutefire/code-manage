package org.example.smartcustomer.service.analysis.chain.incident;

import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.analysis.chain.CapabilityChain;
import org.example.smartcustomer.service.analysis.chain.ChainContext;
import org.example.smartcustomer.service.analysis.chain.ChainResult;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 线上问题排查服务链。
 *
 * 多数据源候选入口搜索：
 *   1. 意图词典匹配 (intent_dict)
 *   2. 语义文档向量检索 (Qdrant)
 *   3. Neo4j Endpoint 关键词搜索
 *   4. 调用链反向追溯
 *
 * 用户选定入口后，通过 /api/analyze/deep 进入深度代码分析。
 */
@Service
public class IncidentDiagnosisChain implements CapabilityChain {

    private final DiagnosisEntryPointSearchService searchService;

    public IncidentDiagnosisChain(DiagnosisEntryPointSearchService searchService) {
        this.searchService = searchService;
    }

    @Override
    public String capability() {
        return "incident_diagnosis";
    }

    @Override
    public ChainResult run(ChainContext context) {
        List<InteractiveAnalysisService.EntryPoint> entries = searchService.search(context.getQuestion());

        InteractiveAnalysisService.EntryPointResult result = new InteractiveAnalysisService.EntryPointResult();
        result.setQuestion(context.getQuestion());
        result.setEntryPoints(entries);
        result.setSharedUnknownFacts(searchService.collectSharedUnknownFacts(entries));
        result.setSummary(String.format("找到 %d 个相关接口，请选择要分析的对象", entries.size()));
        return ChainResult.completed(result);
    }
}
