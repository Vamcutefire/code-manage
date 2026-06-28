package org.example.smartcustomer.service.analysis.chain;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一级功能服务链分发器。
 *
 * Spring 会把所有 CapabilityChain 实现注入进来，这里按 capability 建索引。
 * 新增一个功能方向时，只需要新增一个 CapabilityChain Bean，不需要改 Controller。
 */
@Service
public class CapabilityChainDispatcher {
    private final Map<String, CapabilityChain> chains = new LinkedHashMap<>();

    public CapabilityChainDispatcher(List<CapabilityChain> chainList) {
        for (CapabilityChain chain : chainList) {
            chains.put(chain.capability(), chain);
        }
    }

    public ChainResult dispatch(ChainContext context) {
        String capability = context == null || context.getRoute() == null
            ? "unknown"
            : context.getRoute().getCapability();
        CapabilityChain chain = chains.get(capability);
        if (chain == null) {
            chain = chains.get("code_understanding");
        }
        if (chain == null) {
            throw new IllegalStateException("未找到功能服务链: " + capability);
        }
        return chain.run(context);
    }
}
