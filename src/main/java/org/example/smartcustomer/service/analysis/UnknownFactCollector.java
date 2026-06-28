package org.example.smartcustomer.service.analysis;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class UnknownFactCollector {

    private final DtoFieldResolver dtoFieldResolver;

    public UnknownFactCollector() {
        this.dtoFieldResolver = null;
    }

    public UnknownFactCollector(DtoFieldResolver dtoFieldResolver) {
        this.dtoFieldResolver = dtoFieldResolver;
    }

    public List<UnknownFact> collect(List<BranchPoint> branchPoints, String entryMethodLabel) {
        Map<String, UnknownFact> facts = new LinkedHashMap<>();

        for (BranchPoint branch : branchPoints == null ? List.<BranchPoint>of() : branchPoints) {
            add(facts,
                branch.getRequiredFactKey(),
                branch.getQuestion(),
                "request",
                "决定代码分支: " + branch.getCondition(),
                "true/false");
        }

        if (entryMethodLabel != null && entryMethodLabel.contains("AvApi#query(")) {
            add(facts,
                "request.systemId",
                "请求 systemId",
                "request",
                "影响实时查询权限、变价开关、系统配置判断",
                "systemId=123");
            add(facts,
                "request.sysCode",
                "请求 sysCode",
                "request",
                "影响实时查询权限和系统来源判断",
                "sysCode=APP");
            add(facts,
                "request.options.readCacheOnly",
                "请求 options 是否包含 readCacheOnly",
                "request",
                "影响缓存无数据时是否继续走实时查询",
                "readCacheOnly=true/false");
        }

        if (entryMethodLabel != null && entryMethodLabel.contains("AvApi#queryRealTime")) {
            addRealAvRequestFacts(facts);
        }

        if (entryMethodLabel != null && entryMethodLabel.contains("AvailRealtimeApi#queryAvailRealtime")) {
            add(facts,
                "request.airAvailRealTimeList",
                "验舱验价实时余位请求列表",
                "request",
                "影响验舱验价实时余位查询的航班、航线、日期等核心查询条件",
                "[{flightNo:\"MU5101\", orgAirport:\"SHA\", dstAirport:\"PEK\", departureDate:\"2026-06-24\"}]");
            add(facts,
                "request.systemId",
                "请求 systemId",
                "request",
                "影响验舱验价实时余位查询的调用方身份、权限和配置判断",
                "systemId=123");
        }

        addDtoFieldFacts(facts, entryMethodLabel);

        return new ArrayList<>(facts.values());
    }

    private void addDtoFieldFacts(Map<String, UnknownFact> facts, String entryMethodLabel) {
        if (dtoFieldResolver == null || entryMethodLabel == null || !entryMethodLabel.contains("(")) {
            return;
        }
        for (String paramType : extractParamTypes(entryMethodLabel)) {
            for (DtoFieldResolver.DtoField field : dtoFieldResolver.resolveFields(paramType)) {
                add(facts,
                    "request." + field.getName(),
                    field.getName(),
                    "request DTO: " + simpleName(paramType),
                    buildDtoFieldReason(field, paramType),
                    field.getName() + "=" + exampleValue(field));
            }
        }
    }

    private List<String> extractParamTypes(String methodLabel) {
        int start = methodLabel.indexOf('(');
        int end = methodLabel.lastIndexOf(')');
        if (start < 0 || end <= start) return List.of();
        String params = methodLabel.substring(start + 1, end).trim();
        if (params.isEmpty()) return List.of();
        List<String> types = new ArrayList<>();
        for (String raw : params.split(",")) {
            String type = raw.trim();
            if (type.isEmpty() || isIgnoredParamType(type)) continue;
            types.add(type.replace("List<", "").replace(">", ""));
        }
        return types;
    }

    private boolean isIgnoredParamType(String type) {
        return type.startsWith("javax.servlet.")
            || type.startsWith("jakarta.servlet.")
            || "String".equals(type)
            || type.startsWith("java.lang.");
    }

    private String buildDtoFieldReason(DtoFieldResolver.DtoField field, String paramType) {
        if (field.getComment() != null && !field.getComment().isBlank()) {
            return "来自请求 DTO " + simpleName(paramType) + " 字段注释: " + field.getComment();
        }
        return "来自请求 DTO " + simpleName(paramType) + "，可能影响入口匹配、参数校验或下游代码路径";
    }

    private String exampleValue(DtoFieldResolver.DtoField field) {
        String name = field.getName() == null ? "" : field.getName().toLowerCase();
        if (name.contains("date")) return "2026-06-24";
        if (name.contains("flight")) return "MU5101";
        if (name.contains("airport") || name.contains("city")) return "SHA";
        if (name.contains("id")) return "123";
        if (name.startsWith("is") || "boolean".equalsIgnoreCase(field.getType())) return "true/false";
        return "xxx";
    }

    private String simpleName(String className) {
        if (className == null || className.isBlank()) return "";
        int idx = className.lastIndexOf('.');
        return idx >= 0 ? className.substring(idx + 1) : className;
    }

    private void addRealAvRequestFacts(Map<String, UnknownFact> facts) {
        add(facts,
            "request.flightNo",
            "航班号",
            "request",
            "影响实时余位查询的目标航班，缺失时容易查不到具体航班或落到更宽泛路径",
            "flightNo=MU5101");
        add(facts,
            "request.orgAirport",
            "出发机场三字码",
            "request",
            "影响实时余位查询的出发机场匹配和参数校验",
            "orgAirport=SHA");
        add(facts,
            "request.dstAirport",
            "到达机场三字码",
            "request",
            "影响实时余位查询的到达机场匹配和参数校验",
            "dstAirport=PEK");
        add(facts,
            "request.departureDate",
            "出发日期",
            "request",
            "影响实时余位查询的航班日期匹配和缓存/实时查询范围",
            "departureDate=2026-06-24");
        add(facts,
            "request.avSource",
            "强制使用源",
            "request",
            "影响实时余位查询是否指定供应源或航司源，可能改变下游实时查询实现",
            "avSource=TRAVELSKY");
        add(facts,
            "request.resultType",
            "返回内容类型",
            "request",
            "影响实时余位查询返回直飞、中转或全部结果，默认通常为直飞",
            "resultType=D/T/ALL");
        add(facts,
            "request.includeSav",
            "是否包含婴儿票余位",
            "request",
            "影响实时余位查询后是否继续补查婴儿票余位",
            "includeSav=true/false");
    }

    private void add(Map<String, UnknownFact> facts, String key, String label,
                     String source, String reason, String example) {
        if (key == null || key.isBlank() || facts.containsKey(key)) {
            return;
        }
        UnknownFact fact = new UnknownFact();
        fact.setFactKey(key);
        fact.setLabel(label);
        fact.setSource(source);
        fact.setReason(reason);
        fact.setExample(example);
        fact.setStatus("unknown");
        facts.put(key, fact);
    }
}
