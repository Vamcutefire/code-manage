package org.example.smartcustomer.service.analysis.chain.incident;

import org.example.smartcustomer.service.analysis.chain.CapabilityChain;
import org.example.smartcustomer.service.analysis.chain.ChainContext;
import org.example.smartcustomer.service.analysis.chain.ChainResult;
import org.springframework.stereotype.Service;

/**
 * 线上问题排查服务链。
 *
 * 线上问题排查通常不是一次性枚举事实，而是多轮推进：
 * 1. 理解问题：识别业务域、故障现象、时间范围、入参、环境和配置覆盖点。
 * 2. 入口定位：从业务词、接口、图谱调用关系里找到候选入口。
 * 3. 缺失事实收集：一次性向用户要可能影响分支判断的数据。
 * 4. 链路展开：用户确认入口或补充数据后，再进入 deep-stream 做逐层代码分析。
 *
 * 当前这条链先作为“功能方向边界”。成熟的入口候选搜索仍由 InteractiveAnalysisService
 * 中的旧诊断流程承接，后续可以把入口定位、缺失事实收集、链路展开逐步拆成 ChainNode。
 */
@Service
public class IncidentDiagnosisChain implements CapabilityChain {
    @Override
    public String capability() {
        return "incident_diagnosis";
    }

    @Override
    public ChainResult run(ChainContext context) {
        return ChainResult.continueLegacyEntrySearch(
            "线上问题排查链已识别，入口候选搜索暂由现有诊断流程继续承接");
    }
}
