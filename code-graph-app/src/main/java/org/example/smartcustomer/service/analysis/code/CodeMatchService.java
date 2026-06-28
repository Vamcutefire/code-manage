package org.example.smartcustomer.service.analysis.code;

import org.example.smartcustomer.service.EntityAliasResolver;
import org.example.smartcustomer.service.KnowledgeGraphQueryService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 代码实体匹配服务。
 *
 * 负责：
 * - 根据方法短名、类名、配置、表、外部调用等提示词匹配图谱实体。
 * - 处理方法别名解析，例如 AvApi.query 到 AvApi#query。
 *
 * 不负责：
 * - 判断用户任务类型。
 * - 读取源码片段或分析调用链。
 *
 * 输入：
 * - targetType 和用户/路由提取出的 hint。
 *
 * 输出：
 * - 图谱实体 label 列表。
 */
@Service
public class CodeMatchService {

    private final KnowledgeGraphQueryService kgQueryService;
    private final EntityAliasResolver aliasResolver;

    public CodeMatchService(KnowledgeGraphQueryService kgQueryService,
                            EntityAliasResolver aliasResolver) {
        this.kgQueryService = kgQueryService;
        this.aliasResolver = aliasResolver;
    }

    public List<String> matchLabels(String targetType, String hint, int limit) {
        // 方法目标需要额外做短名/系统别名解析，例如 ATS.AVD.AvApi.query -> AvApi#query。
        if ("method".equals(targetType)) {
            return aliasResolver.resolveMethodLabels(hint, limit);
        }
        // 非方法目标直接按对应图谱 label 检索。
        return kgQueryService.searchNodes(hint, graphTypeForTarget(targetType), limit).stream()
            .map(row -> asString(row.get("label")))
            .filter(label -> label != null && !label.isBlank())
            .collect(Collectors.toList());
    }

    private String graphTypeForTarget(String targetType) {
        // 将路由层的 targetType 映射到 Neo4j 节点 label。
        if ("config".equals(targetType)) return "ConfigKey";
        if ("table".equals(targetType)) return "Table";
        if ("external_call".equals(targetType)) return "ExternalCall";
        if ("class".equals(targetType)) return "Class";
        return "Method";
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
