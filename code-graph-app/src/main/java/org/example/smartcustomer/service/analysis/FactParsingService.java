package org.example.smartcustomer.service.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class FactParsingService {

    private static final Pattern SYSTEM_ID_PATTERN =
        Pattern.compile("(?:systemId|system_id|系统号|系统ID|系统id)\\s*[:=：是]?\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SYS_CODE_PATTERN =
        Pattern.compile("(?:sysCode|sys_code|来源系统|系统来源|渠道)\\s*[:=：是]?\\s*([A-Za-z0-9_-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern READ_CACHE_ONLY_PATTERN =
        Pattern.compile("(?:readCacheOnly|只读缓存|仅查缓存)\\s*[:=：是]?\\s*(true|false|是|否|开|关|1|0)", Pattern.CASE_INSENSITIVE);

    private final ObjectMapper objectMapper = new ObjectMapper();

    public ParseResult parse(String material, List<UnknownFact> expectedFacts) {
        Map<String, ParsedFact> parsed = new LinkedHashMap<>();
        String text = material == null ? "" : material.trim();

        parseJson(text, parsed);
        parseKeyValueAndChinese(text, parsed);

        ParseResult result = new ParseResult();
        result.getParsedFacts().addAll(parsed.values());
        for (UnknownFact expected : expectedFacts == null ? List.<UnknownFact>of() : expectedFacts) {
            if (!parsed.containsKey(expected.getFactKey())) {
                result.getMissingFacts().add(expected);
            } else {
                ParsedFact parsedFact = parsed.get(expected.getFactKey());
                if (parsedFact.getDisplayName() == null || parsedFact.getDisplayName().isBlank()) {
                    parsedFact.setDisplayName(displayName(expected));
                }
            }
        }
        return result;
    }

    private void parseJson(String text, Map<String, ParsedFact> parsed) {
        if (text == null || text.isBlank()) {
            return;
        }
        String candidate = extractJsonCandidate(text);
        if (candidate == null) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(candidate);
            walkJson(root, parsed);
        } catch (Exception ignored) {
            // 非 JSON 材料交给文本规则解析。
        }
    }

    private String extractJsonCandidate(String text) {
        int objectStart = text.indexOf('{');
        int arrayStart = text.indexOf('[');
        int start;
        if (objectStart >= 0 && arrayStart >= 0) {
            start = Math.min(objectStart, arrayStart);
        } else {
            start = Math.max(objectStart, arrayStart);
        }
        if (start < 0) {
            return null;
        }
        int objectEnd = text.lastIndexOf('}');
        int arrayEnd = text.lastIndexOf(']');
        int end = Math.max(objectEnd, arrayEnd);
        return end > start ? text.substring(start, end + 1) : null;
    }

    private void walkJson(JsonNode node, Map<String, ParsedFact> parsed) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String key = field.getKey();
                JsonNode value = field.getValue();
                mapJsonField(key, value, parsed);
                walkJson(value, parsed);
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                walkJson(item, parsed);
            }
        }
    }

    private void mapJsonField(String key, JsonNode value, Map<String, ParsedFact> parsed) {
        String normalizedKey = key == null ? "" : key.toLowerCase(Locale.ROOT);
        if ("systemid".equals(normalizedKey) || "system_id".equals(normalizedKey)) {
            add(parsed, "request.systemId", "请求 systemId", value.asText(), 0.98, key + "=" + value.asText());
        } else if ("syscode".equals(normalizedKey) || "sys_code".equals(normalizedKey)) {
            add(parsed, "request.sysCode", "请求 sysCode", value.asText(), 0.98, key + "=" + value.asText());
        } else if ("readcacheonly".equals(normalizedKey)) {
            add(parsed, "request.options.readCacheOnly", "是否只读缓存", normalizeBoolean(value.asText()), 0.96, key + "=" + value.asText());
        } else if ("options".equals(normalizedKey)) {
            String options = value.isArray() ? value.toString() : value.asText("");
            if (options.toLowerCase(Locale.ROOT).contains("combinewithflt")) {
                add(parsed, "request.options.combineWithFlt", "是否组合航班查询", "true", 0.98, key + "=" + options);
            }
            if (options.toLowerCase(Locale.ROOT).contains("readcacheonly")) {
                add(parsed, "request.options.readCacheOnly", "是否只读缓存", "true", 0.96, key + "=" + options);
            }
        } else if ("combinewithflt".equals(normalizedKey)) {
            add(parsed, "request.options.combineWithFlt", "是否组合航班查询", normalizeBoolean(value.asText()), 0.96, key + "=" + value.asText());
        }
    }

    private void parseKeyValueAndChinese(String text, Map<String, ParsedFact> parsed) {
        if (text == null || text.isBlank()) {
            return;
        }
        Matcher systemId = SYSTEM_ID_PATTERN.matcher(text);
        if (systemId.find()) {
            add(parsed, "request.systemId", "请求 systemId", systemId.group(1), 0.9, systemId.group(0));
        }
        Matcher sysCode = SYS_CODE_PATTERN.matcher(text);
        if (sysCode.find()) {
            add(parsed, "request.sysCode", "请求 sysCode", sysCode.group(1), 0.82, sysCode.group(0));
        }
        Matcher readCacheOnly = READ_CACHE_ONLY_PATTERN.matcher(text);
        if (readCacheOnly.find()) {
            add(parsed, "request.options.readCacheOnly", "是否只读缓存",
                normalizeBoolean(readCacheOnly.group(1)), 0.84, readCacheOnly.group(0));
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("combinewithflt") || text.contains("组合航班") || text.contains("组合查询") || text.contains("组合报价")) {
            add(parsed, "request.options.combineWithFlt", "是否组合航班查询", "true", 0.86, firstEvidence(text, "combineWithFlt", "组合航班", "组合查询", "组合报价"));
        }
    }

    private String normalizeBoolean(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if ("1".equals(normalized) || "true".equals(normalized) || "是".equals(normalized) || "开".equals(normalized)) {
            return "true";
        }
        if ("0".equals(normalized) || "false".equals(normalized) || "否".equals(normalized) || "关".equals(normalized)) {
            return "false";
        }
        return value.trim();
    }

    private String firstEvidence(String text, String... terms) {
        for (String term : terms) {
            if (text.contains(term)) {
                return term;
            }
        }
        return text.length() > 40 ? text.substring(0, 40) : text;
    }

    private void add(Map<String, ParsedFact> parsed, String key, String displayName,
                     String value, double confidence, String evidence) {
        if (key == null || key.isBlank() || value == null || value.isBlank()) {
            return;
        }
        ParsedFact existing = parsed.get(key);
        if (existing != null && existing.getConfidence() >= confidence) {
            return;
        }
        ParsedFact fact = new ParsedFact();
        fact.setFactKey(key);
        fact.setDisplayName(displayName);
        fact.setValue(value);
        fact.setSourceText(evidence);
        fact.setConfidence(confidence);
        fact.setEditable(true);
        fact.setConfirmed(false);
        parsed.put(key, fact);
    }

    private String displayName(UnknownFact fact) {
        if (fact == null) {
            return "";
        }
        return fact.getLabel() == null || fact.getLabel().isBlank() ? fact.getFactKey() : fact.getLabel();
    }

    @Data
    public static class ParseResult {
        private List<ParsedFact> parsedFacts = new ArrayList<>();
        private List<UnknownFact> missingFacts = new ArrayList<>();
    }

    @Data
    public static class ParsedFact {
        private String factKey;
        private String displayName;
        private String value;
        private String sourceText;
        private double confidence;
        private boolean editable;
        private boolean confirmed;
    }
}
