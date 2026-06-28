package org.example.smartcustomer.service.analysis.entrypoint;

import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 入口候选编排服务。
 *
 * 负责：
 * - 汇总各类入口候选匹配器的结果。
 * - 作为后续拆分语义检索、图谱检索、调用链追溯的统一扩展点。
 *
 * 不负责：
 * - 深度代码分析、路径选择或 LLM prompt 组装。
 *
 * 输入：
 * - 用户问题和已命中的入口标识集合。
 *
 * 输出：
 * - EntryPoint 候选列表。
 */
@Service
public class EntryPointCandidateService {

    private final IntentEntryPointMatcher intentEntryPointMatcher;

    public EntryPointCandidateService(IntentEntryPointMatcher intentEntryPointMatcher) {
        this.intentEntryPointMatcher = intentEntryPointMatcher;
    }

    public List<InteractiveAnalysisService.EntryPoint> matchIntentEntryPoints(String question, Set<String> seenIds) {
        return intentEntryPointMatcher.match(question, seenIds);
    }
}
