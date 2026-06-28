package org.example.smartcustomer.service.analysis.intent;

import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 目标实体识别服务。
 *
 * 负责：
 * - 根据任务类型、目标类型分数和提示词确定最终 targetType。
 *
 * 不负责：
 * - 查询实体候选、解析别名或读取代码。
 *
 * 输入：
 * - 初步任务类型、初步目标类型、任务分数、提示词。
 *
 * 输出：
 * - endpoint / method / config / table / external_call / system 等目标类型。
 */
@Service
public class EntityTargetResolver {

    public String resolveTargetType(String taskType, String targetType, double taskScore, List<String> hints) {
        // inventory 使用显式目标；如果用户只说“盘点系统”，目标暂记为 system。
        if ("inventory".equals(taskType) && taskScore >= 0.7) {
            return "unknown".equals(targetType) ? "system" : targetType;
        }
        // 诊断问题默认从接口入口排查，因为线上问题通常需要先定位入口。
        if ("diagnosis".equals(taskType) && "unknown".equals(targetType)) {
            return "endpoint";
        }
        // 链路追踪一旦有实体提示词，就按方法目标处理，后续由 CodeMatchService 解析候选方法。
        if ("trace".equals(taskType) && hints != null && !hints.isEmpty()) {
            return "method";
        }
        // 影响面问题没有明确目标时，默认按方法影响面处理。
        if ("impact".equals(taskType) && "unknown".equals(targetType)) {
            return "method";
        }
        return targetType;
    }
}
