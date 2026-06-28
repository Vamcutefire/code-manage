package org.example.smartcustomer.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.File;
import java.util.*;
import java.util.regex.Matcher;import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * L1 静态引用验证服务。
 *
 * 输入一段文字（文档/Jira描述/操作手册），自动提取：
 *  - API 路由（GET /xxx、POST /yyy）
 *  - 配置项（xxx.yyy.zzz 格式）
 *  - 类名.方法名（Class.method()）
 *  - 类名（大驼峰）
 *  - 数据库表名
 *  - 文件路径（src/main/java/...）
 *
 * 对照 system_index.json + code_index.json + knowledge_graph.json 逐项验证。
 */
@Slf4j
@Service
public class L1VerificationService {

    private final CodeIndexConfig config;
    private final KnowledgeGraphQueryService kgQueryService;
    private final ObjectMapper mapper = new ObjectMapper();

    // 验证用符号表（从 system_index.json 加载）
    private Set<String> endpointSet = new HashSet<>();
    private List<String> endpointList = new ArrayList<>();
    private Set<String> tableSet = new HashSet<>();
    private List<String> tableList = new ArrayList<>();
    private Set<String> configKeySet = new HashSet<>();
    private List<String> configKeyList = new ArrayList<>();
    private Set<String> externalApiSet = new HashSet<>();
    private Set<String> dependencySet = new HashSet<>();

    // 从 code_index.json 加载的类名集合
    private Set<String> classNameSet = new HashSet<>();
    private List<String> classNameList = new ArrayList<>();
    private Map<String, String> classToFile = new HashMap<>();

    // 从 knowledge_graph.json 加载的方法集合
    private Set<String> methodLabelSet = new HashSet<>();

    // 提取正则
    private static final Pattern ENDPOINT_PATTERN =
        Pattern.compile("(GET|POST|PUT|DELETE|PATCH)\\s+(/[A-Za-z0-9/{}_\\-]+)");
    private static final Pattern CONFIG_KEY_PATTERN =
        Pattern.compile("\\b([a-z][a-z0-9\\-]*(?:\\.[a-z0-9\\-]+){1,})\\b");
    private static final Pattern METHOD_CALL_PATTERN =
        Pattern.compile("([A-Z][A-Za-z0-9]+)\\.([a-z][A-Za-z0-9]+)\\(\\)");
    private static final Pattern CLASS_NAME_PATTERN =
        Pattern.compile("\\b([A-Z][A-Za-z0-9]{2,}(?:Service|Controller|Publisher|Handler|Dao|Mapper|Client|Manager|Worker|Helper|Utils?|Config|Bean|Listener|Task|Job|Receiver|Sender|Interceptor|Filter|Advice|Aspect|Component|Repository|Entity|Dto|Vo|Request|Response))\\b");
    private static final Pattern FILE_PATH_PATTERN =
        Pattern.compile("(src/main/java/[A-Za-z0-9/]+\\.java)");

    public L1VerificationService(CodeIndexConfig config,
                                  KnowledgeGraphQueryService kgQueryService) {
        this.config = config;
        this.kgQueryService = kgQueryService;
    }

    @PostConstruct
    public void init() {
        loadSystemIndex();
        loadCodeIndex();
        loadMethodLabels();
        log.info("L1 验证服务初始化完成: {} 个端点, {} 个表, {} 个配置项, {} 个类, {} 个方法",
            endpointSet.size(), tableSet.size(), configKeySet.size(),
            classNameSet.size(), methodLabelSet.size());
    }

    /** 符号表统计（供 /api/verify/stats 调用） */
    public Map<String, Object> getStats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("endpoints", endpointSet.size());
        stats.put("tables", tableSet.size());
        stats.put("configKeys", configKeySet.size());
        stats.put("classes", classNameSet.size());
        stats.put("methods", methodLabelSet.size());
        stats.put("externalApis", externalApiSet.size());
        stats.put("dependencies", dependencySet.size());
        return stats;
    }

    private void loadSystemIndex() {
        try {
            File file = new File(config.getSystemIndexPath());
            if (!file.exists()) {
                log.warn("system_index.json 不存在: {}", file.getAbsolutePath());
                return;
            }
            JsonNode root = mapper.readTree(file);
            for (JsonNode e : root.path("endpoints")) {
                String method = e.path("method").asText("");
                String path = e.path("path").asText("");
                String ep = method + " " + path;
                endpointSet.add(ep);
                endpointList.add(ep);
            }
            for (JsonNode t : root.path("tables")) {
                String name = t.path("name").asText("");
                if (!name.isEmpty()) {
                    tableSet.add(name.toLowerCase());
                    tableList.add(name);
                }
            }
            for (JsonNode c : root.path("configKeys")) {
                String key = c.path("key").asText("");
                if (!key.isEmpty()) {
                    configKeySet.add(key);
                    configKeyList.add(key);
                }
            }
            for (JsonNode e : root.path("externalApis")) {
                String target = e.path("target").asText("");
                if (!target.isEmpty()) externalApiSet.add(target);
            }
            for (JsonNode d : root.path("dependencies")) {
                String id = d.path("groupId").asText("") + ":" + d.path("artifactId").asText("");
                if (!id.equals(":")) dependencySet.add(id);
            }
        } catch (Exception e) {
            log.error("加载 system_index.json 失败: {}", e.getMessage());
        }
    }

    private void loadCodeIndex() {
        try {
            File file = new File(config.getCodeIndexPath());
            if (!file.exists()) return;
            JsonNode root = mapper.readTree(file);
            for (JsonNode f : root.path("files")) {
                String filePath = f.path("path").asText("");
                for (JsonNode c : f.path("classes")) {
                    String name = c.path("name").asText("");
                    String qualified = c.path("qualifiedName").asText(name);
                    if (!name.isEmpty()) {
                        classNameSet.add(name);
                        classNameList.add(name);
                        classToFile.put(name, filePath);
                    }
                }
            }
        } catch (Exception e) {
            log.error("加载 code_index.json 失败: {}", e.getMessage());
        }
    }

    private void loadMethodLabels() {
        try {
            File file = new File(config.getKnowledgeGraphPath());
            if (!file.exists()) return;
            JsonNode root = mapper.readTree(file);
            for (JsonNode n : root.path("nodes")) {
                if ("Method".equals(n.path("type").asText(""))) {
                    methodLabelSet.add(n.path("label").asText(""));
                }
            }
        } catch (Exception e) {
            log.error("加载 knowledge_graph.json 失败: {}", e.getMessage());
        }
    }

    /**
     * 验证一段文字中的所有引用。
     */
    public VerificationReport verify(String text) {
        List<VerificationItem> items = new ArrayList<>();

        // 1. API 路由
        items.addAll(verifyEndpoints(text));
        // 2. 配置项
        items.addAll(verifyConfigKeys(text));
        // 3. 类名.方法名
        items.addAll(verifyMethodCalls(text));
        // 4. 类名
        items.addAll(verifyClassNames(text));
        // 5. 数据库表名
        items.addAll(verifyTableNames(text));
        // 6. 文件路径
        items.addAll(verifyFilePaths(text));

        // 统计
        int passed = (int) items.stream().filter(i -> i.status == Status.PASS).count();
        int failed = (int) items.stream().filter(i -> i.status == Status.FAIL).count();
        int approx = (int) items.stream().filter(i -> i.status == Status.APPROXIMATE).count();

        VerificationReport report = new VerificationReport();
        report.setText(text);
        report.setItems(items);
        report.setTotal(items.size());
        report.setPassed(passed);
        report.setFailed(failed);
        report.setApproximate(approx);
        report.setSummary(String.format("验证 %d 项: %d 通过, %d 近似, %d 失败",
            items.size(), passed, approx, failed));
        return report;
    }

    // ---------- 各类验证 ----------

    private List<VerificationItem> verifyEndpoints(String text) {
        List<VerificationItem> items = new ArrayList<>();
        Matcher m = ENDPOINT_PATTERN.matcher(text);
        while (m.find()) {
            String ep = m.group(1) + " " + m.group(2);
            VerificationItem item = new VerificationItem();
            item.setType("API路由");
            item.setReference(ep);
            item.setExtracted(m.group(0));
            if (endpointSet.contains(ep)) {
                item.setStatus(Status.PASS);
                item.setMessage("存在");
                item.setDetails(List.of("匹配: " + ep));
            } else {
                List<String> similar = findSimilar(ep, endpointList, 3);
                if (!similar.isEmpty()) {
                    item.setStatus(Status.APPROXIMATE);
                    item.setMessage("未精确匹配，相似项: " + String.join(", ", similar));
                    item.setDetails(similar);
                } else {
                    item.setStatus(Status.FAIL);
                    item.setMessage("不存在");
                }
            }
            items.add(item);
        }
        return items;
    }

    private List<VerificationItem> verifyConfigKeys(String text) {
        List<VerificationItem> items = new ArrayList<>();
        Matcher m = CONFIG_KEY_PATTERN.matcher(text);
        Set<String> seen = new HashSet<>();
        while (m.find()) {
            String key = m.group(1);
            if (seen.contains(key)) continue;
            seen.add(key);

            // 过滤掉明显不是配置项的（如包名 com.xxx）
            if (key.startsWith("com.") || key.startsWith("org.") || key.startsWith("java.")) continue;

            VerificationItem item = new VerificationItem();
            item.setType("配置项");
            item.setReference(key);
            item.setExtracted(key);
            if (configKeySet.contains(key)) {
                item.setStatus(Status.PASS);
                item.setMessage("存在");
            } else {
                List<String> similar = findSimilar(key, configKeyList, 3);
                if (!similar.isEmpty()) {
                    item.setStatus(Status.APPROXIMATE);
                    item.setMessage("未精确匹配，相似项: " + String.join(", ", similar));
                    item.setDetails(similar);
                } else {
                    item.setStatus(Status.FAIL);
                    item.setMessage("不存在");
                }
            }
            items.add(item);
        }
        return items;
    }

    private List<VerificationItem> verifyMethodCalls(String text) {
        List<VerificationItem> items = new ArrayList<>();
        Matcher m = METHOD_CALL_PATTERN.matcher(text);
        while (m.find()) {
            String className = m.group(1);
            String methodName = m.group(2);
            String ref = className + "." + methodName + "()";

            VerificationItem item = new VerificationItem();
            item.setType("类.方法");
            item.setReference(ref);
            item.setExtracted(m.group(0));

            // 检查类是否存在
            if (!classNameSet.contains(className)) {
                item.setStatus(Status.FAIL);
                item.setMessage("类不存在: " + className);
                items.add(item);
                continue;
            }

            // 检查方法是否存在（在 methodLabelSet 中搜索）
            boolean methodFound = false;
            String matchedLabel = null;
            for (String label : methodLabelSet) {
                if (label.contains(className + "#" + methodName)) {
                    methodFound = true;
                    matchedLabel = label;
                    break;
                }
            }
            if (methodFound) {
                item.setStatus(Status.PASS);
                item.setMessage("存在: " + matchedLabel);
                item.setDetails(List.of(matchedLabel));
            } else {
                item.setStatus(Status.FAIL);
                item.setMessage("类存在但方法不存在: " + className + " 中未找到 " + methodName + "()");
                // 补充该类已有的方法
                List<String> classMethods = methodLabelSet.stream()
                    .filter(l -> l.contains(className + "#"))
                    .limit(5)
                    .collect(Collectors.toList());
                if (!classMethods.isEmpty()) {
                    item.setDetails(classMethods);
                }
            }
            items.add(item);
        }
        return items;
    }

    private List<VerificationItem> verifyClassNames(String text) {
        List<VerificationItem> items = new ArrayList<>();
        Matcher m = CLASS_NAME_PATTERN.matcher(text);
        Set<String> seen = new HashSet<>();
        while (m.find()) {
            String name = m.group(1);
            if (seen.contains(name)) continue;
            seen.add(name);

            VerificationItem item = new VerificationItem();
            item.setType("类名");
            item.setReference(name);
            item.setExtracted(name);
            if (classNameSet.contains(name)) {
                item.setStatus(Status.PASS);
                item.setMessage("存在");
                String file = classToFile.get(name);
                if (file != null) {
                    item.setDetails(List.of("文件: " + file));
                }
                // 从图谱查询该类方法
                try {
                    // 需要全限定名，从 classToFile 反查不到，用模糊查询
                    List<Map<String, Object>> methods = kgQueryService.searchNodes(name, "Class", 1);
                    if (!methods.isEmpty()) {
                        String fullLabel = (String) methods.get(0).get("label");
                        List<Map<String, Object>> classMethods = kgQueryService.findClassMethods(fullLabel, 10);
                        List<String> methodNames = classMethods.stream()
                            .map(mm -> (String) mm.get("method"))
                            .collect(Collectors.toList());
                        item.setDetails(methodNames);
                    }
                } catch (Exception e) {
                    // 忽略图谱查询失败
                }
            } else {
                List<String> similar = findSimilar(name, classNameList, 3);
                if (!similar.isEmpty()) {
                    item.setStatus(Status.APPROXIMATE);
                    item.setMessage("未精确匹配，相似项: " + String.join(", ", similar));
                    item.setDetails(similar);
                } else {
                    item.setStatus(Status.FAIL);
                    item.setMessage("不存在");
                }
            }
            items.add(item);
        }
        return items;
    }

    private List<VerificationItem> verifyTableNames(String text) {
        List<VerificationItem> items = new ArrayList<>();
        // 反向匹配：遍历已知表名，看 text 中是否提到
        for (String table : tableList) {
            if (text.toLowerCase().contains(table.toLowerCase())) {
                VerificationItem item = new VerificationItem();
                item.setType("数据库表");
                item.setReference(table);
                item.setExtracted(table);
                item.setStatus(Status.PASS);
                item.setMessage("存在");
                items.add(item);
            }
        }
        return items;
    }

    private List<VerificationItem> verifyFilePaths(String text) {
        List<VerificationItem> items = new ArrayList<>();
        Matcher m = FILE_PATH_PATTERN.matcher(text);
        while (m.find()) {
            String path = m.group(1);
            VerificationItem item = new VerificationItem();
            item.setType("文件路径");
            item.setReference(path);
            item.setExtracted(path);
            // 检查 classToFile 中是否有这个路径
            if (classToFile.containsValue(path)) {
                item.setStatus(Status.PASS);
                item.setMessage("存在");
            } else {
                item.setStatus(Status.FAIL);
                item.setMessage("文件不存在于代码索引中");
            }
            items.add(item);
        }
        return items;
    }

    // ---------- 工具方法 ----------

    /** 编辑距离相似度匹配 */
    private List<String> findSimilar(String input, List<String> candidates, int maxResults) {
        return candidates.stream()
            .filter(c -> !c.equals(input))
            .map(c -> new AbstractMap.SimpleEntry<>(c, levenshtein(input.toLowerCase(), c.toLowerCase())))
            .filter(e -> e.getValue() <= Math.min(5, input.length() / 2))
            .sorted(Comparator.comparingInt(AbstractMap.SimpleEntry::getValue))
            .limit(maxResults)
            .map(AbstractMap.SimpleEntry::getKey)
            .collect(Collectors.toList());
    }

    private int levenshtein(String a, String b) {
        int[][] dp = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) dp[i][0] = i;
        for (int j = 0; j <= b.length(); j++) dp[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                dp[i][j] = Math.min(Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost);
            }
        }
        return dp[a.length()][b.length()];
    }

    // ---------- 数据结构 ----------

    public enum Status {
        PASS, APPROXIMATE, FAIL
    }

    @Data
    public static class VerificationItem {
        private String type;          // 验证类型
        private String reference;     // 提取的引用
        private String extracted;     // 原文匹配片段
        private Status status;        // PASS / APPROXIMATE / FAIL
        private String message;       // 验证消息
        private List<String> details; // 详情（相似项/方法列表等）
    }

    @Data
    public static class VerificationReport {
        private String text;
        private List<VerificationItem> items;
        private int total;
        private int passed;
        private int failed;
        private int approximate;
        private String summary;
    }
}
