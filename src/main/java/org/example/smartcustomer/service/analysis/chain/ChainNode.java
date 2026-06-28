package org.example.smartcustomer.service.analysis.chain;

/**
 * 服务链内部的最小可观测步骤。
 *
 * 设计意图：
 * - 每个节点只做一件事，例如“定位实体”“读取调用链”“生成报告”。
 * - 节点执行前后可以统一写 trace，右侧日志就能看到完整流转。
 * - 节点可以暂停并返回 WAITING_USER，让前端收集用户补充数据后恢复。
 */
public interface ChainNode {
    String name();

    ChainResult run(ChainContext context);
}
