package org.example.smartcustomer.service.analysis.chain;

/**
 * 服务链执行状态。
 *
 * COMPLETED：当前链已经产出可返回给前端的结果。
 * WAITING_USER：当前链需要用户补充信息或确认方向，前端应展示交互控件。
 * CONTINUE_LEGACY_ENTRY_SEARCH：临时过渡状态，表示该能力已经识别为线上问题排查，
 * 但入口候选搜索仍复用 InteractiveAnalysisService 中的成熟实现，后续会继续拆成节点。
 * FAILED：链执行失败，调用方可将 message 展示给用户或记录到 trace。
 */
public enum ChainStatus {
    COMPLETED,
    WAITING_USER,
    CONTINUE_LEGACY_ENTRY_SEARCH,
    FAILED
}
