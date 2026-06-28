package org.example.smartcustomer.service.analysis.chain.inventory;

import org.example.smartcustomer.service.InteractiveAnalysisService;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.chain.CapabilityChain;
import org.example.smartcustomer.service.analysis.chain.ChainContext;
import org.example.smartcustomer.service.analysis.chain.ChainResult;
import org.example.smartcustomer.service.analysis.entrypoint.BusinessDomainEndpointInventoryService;
import org.example.smartcustomer.service.analysis.entrypoint.EndpointInventoryService;
import org.example.smartcustomer.service.analysis.entrypoint.GraphNodeInventoryService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 接口/配置/表盘点服务链。
 *
 * 当前链负责“确定性事实枚举”，不让 LLM 参与事实列表生成：
 * - endpoint 读取 Neo4j Endpoint -[:HANDLED_BY]-> Method。
 * - config/table/external_call 读取对应图谱节点。
 * - business_domain scope 下的 endpoint 会结合业务词缩小范围。
 *
 * 后续可以继续拆成 EndpointInventoryNode、ConfigInventoryNode 等节点。
 */
@Service
public class InventoryChain implements CapabilityChain {
    private final EndpointInventoryService endpointInventoryService;
    private final BusinessDomainEndpointInventoryService businessDomainEndpointInventoryService;
    private final GraphNodeInventoryService graphNodeInventoryService;

    public InventoryChain(EndpointInventoryService endpointInventoryService,
                          BusinessDomainEndpointInventoryService businessDomainEndpointInventoryService,
                          GraphNodeInventoryService graphNodeInventoryService) {
        this.endpointInventoryService = endpointInventoryService;
        this.businessDomainEndpointInventoryService = businessDomainEndpointInventoryService;
        this.graphNodeInventoryService = graphNodeInventoryService;
    }

    @Override
    public String capability() {
        return "inventory";
    }

    @Override
    public ChainResult run(ChainContext context) {
        QuestionRoute route = context.getRoute();
        List<InteractiveAnalysisService.EntryPoint> entries;
        if ("endpoint".equals(route.getTargetType())) {
            entries = "business_domain".equals(route.getScope())
                ? businessDomainEndpointInventoryService.listBusinessDomainEndpoints(
                    context.getQuestion(), route.getBusinessTerms(), route.getTargetHints())
                : endpointInventoryService.listAllEndpoints();
        } else if ("config".equals(route.getTargetType())) {
            entries = graphNodeInventoryService.listNodes("ConfigKey", "配置项");
        } else if ("table".equals(route.getTargetType())) {
            entries = graphNodeInventoryService.listNodes("Table", "数据表");
        } else if ("external_call".equals(route.getTargetType())) {
            entries = graphNodeInventoryService.listNodes("ExternalCall", "外部调用");
        } else {
            entries = graphNodeInventoryService.listNodes("Project", "系统对象");
        }

        InteractiveAnalysisService.EntryPointResult result = new InteractiveAnalysisService.EntryPointResult();
        result.setQuestion(context.getQuestion());
        result.setEntryPoints(entries);
        result.setSharedUnknownFacts(List.of());
        result.setSummary(summary(route.getTargetType(), entries.size()));
        return ChainResult.completed(result);
    }

    private String summary(String targetType, int count) {
        if ("endpoint".equals(targetType)) return String.format("找到 %d 个 API 端点", count);
        if ("config".equals(targetType)) return String.format("找到 %d 个配置项", count);
        if ("table".equals(targetType)) return String.format("找到 %d 张数据表", count);
        if ("external_call".equals(targetType)) return String.format("找到 %d 个外部调用", count);
        return String.format("找到 %d 个对象", count);
    }
}
