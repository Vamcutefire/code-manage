package org.example.smartcustomer.service.analysis.chain;

/**
 * 一个一级功能方向对应一条 CapabilityChain。
 *
 * 例如：
 * - incident_diagnosis：线上问题排查链
 * - requirement_assessment：需求评估链
 * - inventory：接口/配置/表盘点链
 *
 * 每条链内部可以继续由多个 ChainNode 组成。调用方只关心 capability() 和 run()，
 * 不需要知道链内部到底用了 LLM、Neo4j、Qdrant 还是 MySQL。
 */
public interface CapabilityChain {
    String capability();

    ChainResult run(ChainContext context);
}
