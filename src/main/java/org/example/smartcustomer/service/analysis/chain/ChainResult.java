package org.example.smartcustomer.service.analysis.chain;

import lombok.Data;
import org.example.smartcustomer.service.InteractiveAnalysisService;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 服务链统一返回值。
 *
 * 当前前端仍消费 EntryPointResult，因此 result 中暂时保留 entryPointResult。
 * 后续如果新增“需求评估报告”“影响面报告”等专用响应，可以继续放在 payload，
 * Controller 再按 capability 输出不同视图。
 */
@Data
public class ChainResult {
    private ChainStatus status = ChainStatus.COMPLETED;
    private String message = "";
    private InteractiveAnalysisService.EntryPointResult entryPointResult;
    private Map<String, Object> payload = new LinkedHashMap<>();

    public static ChainResult completed(InteractiveAnalysisService.EntryPointResult result) {
        ChainResult chainResult = new ChainResult();
        chainResult.setStatus(ChainStatus.COMPLETED);
        chainResult.setEntryPointResult(result);
        return chainResult;
    }

    public static ChainResult waitingUser(InteractiveAnalysisService.EntryPointResult result) {
        ChainResult chainResult = completed(result);
        chainResult.setStatus(ChainStatus.WAITING_USER);
        return chainResult;
    }

    public static ChainResult continueLegacyEntrySearch(String message) {
        ChainResult chainResult = new ChainResult();
        chainResult.setStatus(ChainStatus.CONTINUE_LEGACY_ENTRY_SEARCH);
        chainResult.setMessage(message);
        return chainResult;
    }
}
