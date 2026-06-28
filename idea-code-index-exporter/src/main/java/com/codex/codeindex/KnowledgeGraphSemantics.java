package com.codex.codeindex;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class KnowledgeGraphSemantics {
    private static final Pattern SELECT_TABLE = Pattern.compile("(?i)\\b(?:from|join)\\s+([`\"A-Za-z0-9_.]+)");
    private static final Pattern INSERT_TABLE = Pattern.compile("(?i)\\binsert\\s+into\\s+([`\"A-Za-z0-9_.]+)");
    private static final Pattern UPDATE_TABLE = Pattern.compile("(?i)\\bupdate\\s+([`\"A-Za-z0-9_.]+)");
    private static final Pattern DELETE_TABLE = Pattern.compile("(?i)\\bdelete\\s+from\\s+([`\"A-Za-z0-9_.]+)");

    private KnowledgeGraphSemantics() {
    }

    static List<TableAccess> extractTableAccesses(String text) {
        LinkedHashSet<TableAccess> accesses = new LinkedHashSet<>();
        addMatches(accesses, SELECT_TABLE, text, "READS_TABLE");
        addMatches(accesses, INSERT_TABLE, text, "WRITES_TABLE");
        addMatches(accesses, UPDATE_TABLE, text, "WRITES_TABLE");
        addMatches(accesses, DELETE_TABLE, text, "WRITES_TABLE");
        return new ArrayList<>(accesses);
    }

    static OperationProfile profileOperation(String methodName, List<TableAccess> tableAccesses) {
        String nameIntent = nameIntent(methodName);
        String actualIntent = actualIntent(tableAccesses);
        boolean conflict = nameIntent != null && actualIntent != null && !nameIntent.equals(actualIntent);
        return new OperationProfile(nameIntent, actualIntent, conflict);
    }

    static String semanticDocument(SemanticInput input) {
        List<String> lines = new ArrayList<>();
        addLine(lines, "类型", input.entryType());
        addLine(lines, "方法", input.methodLabel());
        addLine(lines, "所属类", input.className());
        addLine(lines, "方法名", input.methodName());
        addLine(lines, "接口", input.endpoint());
        addLine(lines, "注释", input.javadoc());
        addLine(lines, "参数", join(input.parameterTypes()));
        addLine(lines, "返回", input.returnType());
        addLine(lines, "调用", join(input.calledMethods()));
        addLine(lines, "读取表", join(input.readTables()));
        addLine(lines, "写入表", join(input.writeTables()));
        addLine(lines, "配置", join(input.relatedConfigs()));
        addLine(lines, "语义标签", join(input.semanticTags()));
        return String.join("\n", lines);
    }

    private static void addMatches(Set<TableAccess> accesses, Pattern pattern, String text, String edgeType) {
        Matcher matcher = pattern.matcher(safeText(text));
        while (matcher.find()) {
            String table = cleanTable(matcher.group(1));
            if (isUsefulTable(table)) {
                accesses.add(new TableAccess(table, edgeType));
            }
        }
    }

    private static String nameIntent(String methodName) {
        String lower = safeText(methodName).toLowerCase(Locale.ROOT);
        if (lower.matches(".*(get|query|qry|find|search|list|count|select|load).*")) {
            return "READ";
        }
        if (lower.matches(".*(create|insert|add|save|update|modify|delete|remove|write|submit|set).*")) {
            return "WRITE";
        }
        return null;
    }

    private static String actualIntent(List<TableAccess> accesses) {
        boolean reads = false;
        boolean writes = false;
        for (TableAccess access : accesses) {
            if ("READS_TABLE".equals(access.edgeType())) {
                reads = true;
            } else if ("WRITES_TABLE".equals(access.edgeType())) {
                writes = true;
            }
        }
        if (writes) {
            return "WRITE";
        }
        if (reads) {
            return "READ";
        }
        return null;
    }

    private static void addLine(List<String> lines, String key, String value) {
        if (value != null && !value.isBlank()) {
            lines.add(key + ": " + value);
        }
    }

    private static String join(List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        List<String> cleaned = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                cleaned.add(value);
            }
        }
        return cleaned.isEmpty() ? null : String.join(", ", cleaned);
    }

    private static String cleanTable(String value) {
        return safeText(value).replace("`", "").replace("\"", "").trim();
    }

    private static boolean isUsefulTable(String table) {
        return table != null && !table.contains("$") && table.length() >= 2 && table.length() <= 120;
    }

    private static String safeText(String value) {
        return value == null ? "" : value;
    }

    record TableAccess(String table, String edgeType) {
    }

    record OperationProfile(String nameIntent, String actualIntent, boolean conflict) {
    }

    record SemanticInput(
            String entryType,
            String methodLabel,
            String className,
            String methodName,
            String endpoint,
            String javadoc,
            List<String> parameterTypes,
            String returnType,
            List<String> calledMethods,
            List<String> readTables,
            List<String> writeTables,
            List<String> relatedConfigs,
            List<String> semanticTags
    ) {
    }
}
