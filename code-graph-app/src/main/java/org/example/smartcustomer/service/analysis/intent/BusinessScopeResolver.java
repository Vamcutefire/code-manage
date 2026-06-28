package org.example.smartcustomer.service.analysis.intent;

import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 业务范围识别服务。
 *
 * 负责：
 * - 根据任务类型、候选业务提示词和任务分数判断问题作用范围。
 *
 * 不负责：
 * - 修正意图识别规则或实际过滤业务数据。
 *
 * 输入：
 * - 任务类型、提示词、任务置信分。
 *
 * 输出：
 * - all / system / business_domain / selected_target 等范围标识。
 */
@Service
public class BusinessScopeResolver {

    public String resolveScope(String taskType, List<String> hints, double taskScore) {
        // 当前行为保持兼容：inventory 高置信时仍视为全量盘点。
        // 后续要修“查询余位相关所有接口”时，应在这里根据 hints 返回 business_domain。
        if ("inventory".equals(taskType) && taskScore >= 0.7) {
            return "all";
        }
        // 诊断类问题如果带业务词，就进入业务域诊断；这会帮助后续候选入口和缺失参数收敛。
        if ("diagnosis".equals(taskType)) {
            return hints == null || hints.isEmpty() ? "system" : "business_domain";
        }
        // 其他任务带 hint 时，通常说明用户已经给出了一个目标对象。
        return hints == null || hints.isEmpty() ? "system" : "selected_target";
    }
}
