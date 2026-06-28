package org.example.smartcustomer.service.analysis.dialog;

/**
 * 智能对话分析阶段。
 *
 * 负责：
 * - 统一描述后端分析过程中的关键状态节点。
 *
 * 不负责：
 * - 记录日志、持久化事件或决定下一步动作。
 */
public enum AnalysisStage {
    QUESTION_RECEIVED,
    INTENT_ROUTING,
    BUSINESS_SCOPE_RESOLVED,
    ENTRYPOINT_MATCHING,
    ENDPOINT_INVENTORY,
    GRAPH_QUERY,
    VECTOR_SEARCH,
    CODE_SNIPPET_LOADING,
    UNKNOWN_FACT_COLLECTING,
    PATH_CANDIDATE_BUILDING,
    LLM_PROMPT_BUILDING,
    LLM_STREAMING,
    ANALYSIS_COMPLETED,
    ANALYSIS_FAILED
}
