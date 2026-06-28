package org.example.smartcustomer.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.*;

/**
 * L3 执行级验证服务（交互式，非沙箱）。
 *
 * 与 L1/L2 的区别：
 *  L1: 验证引用是否存在（表名/接口/配置）
 *  L2: 验证操作语义是否匹配（文档说做A，代码是否做A）
 *  L3: 验证操作是否可正确执行（SQL 会不会报错、API 会不会返回预期结果）
 *
 * 交互式流程（两阶段）：
 *  Phase 1 - analyze: 从文字提取可执行操作，对照已有数据源识别缺失信息
 *  Phase 2 - verify:  用户补充缺失数据后，LLM 综合判断每个操作的可执行性
 *
 * 不需要沙箱环境，系统列出"缺什么数据"，用户手动补充。
 */
@Slf4j
@Service
public class L3VerificationService {

    private final DashScopeClient dashScopeClient;
    private final CodeIndexConfig config;
    private final ObjectMapper mapper = new ObjectMapper();

    // 从 system_index.json 加载的符号表
    private List<Map<String, Object>> tables = new ArrayList<>();
    private List<Map<String, Object>> endpoints = new ArrayList<>();
    private List<Map<String, Object>> mapperStatements = new ArrayList<>();
    private List<Map<String, Object>> configKeys = new ArrayList<>();

    public L3VerificationService(DashScopeClient dashScopeClient, CodeIndexConfig config) {
        this.dashScopeClient = dashScopeClient;
        this.config = config;
        loadSystemIndex();
    }

    private void loadSystemIndex() {
        try {
            File file = new File(config.getSystemIndexPath());
            if (!file.exists()) return;
            JsonNode root = mapper.readTree(file);
            for (JsonNode t : root.path("tables")) {
                Map<String, Object> m = new HashMap<>();
                m.put("name", t.path("name").asText(""));
                m.put("sources", t.path("sources").toString());
                tables.add(m);
            }
            for (JsonNode e : root.path("endpoints")) {
                Map<String, Object> m = new HashMap<>();
                m.put("method", e.path("method").asText(""));
                m.put("path", e.path("path").asText(""));
                m.put("handler", e.path("handler").asText(""));
                m.put("className", e.path("className").asText(""));
                m.put("file", e.path("file").asText(""));
                endpoints.add(m);
            }
            for (JsonNode m : root.path("mapperStatements")) {
                Map<String, Object> map = new HashMap<>();
                map.put("id", m.path("id").asText(""));
                map.put("namespace", m.path("namespace").asText(""));
                map.put("operation", m.path("operation").asText(""));
                map.put("file", m.path("file").asText(""));
                map.put("sql", m.path("sql").asText(""));
                map.put("tables", m.path("tables").toString());
                mapperStatements.add(map);
            }
            for (JsonNode c : root.path("configKeys")) {
                Map<String, Object> m = new HashMap<>();
                m.put("key", c.path("key").asText(""));
                m.put("value", c.path("value").asText(""));
                m.put("file", c.path("file").asText(""));
                configKeys.add(m);
            }
            log.info("L3 符号表加载: {} 表, {} 端点, {} mapper, {} 配置",
                tables.size(), endpoints.size(), mapperStatements.size(), configKeys.size());
        } catch (Exception e) {
            log.error("加载 system_index.json 失败: {}", e.getMessage());
        }
    }

    // ==================== Phase 1: 分析 ====================

    /**
     * 分析阶段：提取操作步骤，识别缺失数据。
     */
    public L3Analysis analyze(String text) {
        log.info("L3 分析阶段, 文本长度: {}", text.length());

        // 1. LLM 提取可执行操作 + 每个操作需要的验证数据
        List<L3Operation> operations = extractOperations(text);
        log.info("提取到 {} 个可执行操作", operations.size());

        // 2. 对每个操作，对照已有符号表，识别缺失数据
        for (L3Operation op : operations) {
            identifyMissingData(op);
        }

        // 3. 汇总
        L3Analysis analysis = new L3Analysis();
        analysis.setText(text);
        analysis.setOperations(operations);
        int totalNeeds = 0;
        int missing = 0;
        for (L3Operation op : operations) {
            totalNeeds += op.getVerificationNeeds() != null ? op.getVerificationNeeds().size() : 0;
            if (op.getMissingData() != null) missing += op.getMissingData().size();
        }
        analysis.setTotalOperations(operations.size());
        analysis.setTotalNeeds(totalNeeds);
        analysis.setMissingDataCount(missing);
        analysis.setSummary(String.format("分析 %d 个操作, 需验证 %d 项, 缺失 %d 项数据",
            operations.size(), totalNeeds, missing));
        return analysis;
    }

    /** LLM 提取可执行操作 */
    private List<L3Operation> extractOperations(String text) {
        String prompt = String.format(
            "分析以下文字，提取其中描述的「可执行操作」。\n" +
            "可执行操作是指：SQL 语句、API 调用、命令执行、配置修改等可以在系统中实际执行的操作。\n\n" +
            "文字：\n%s\n\n" +
            "以 JSON 数组格式输出，每个元素：\n" +
            "{\n" +
            "  \"step\": 步骤编号(整数),\n" +
            "  \"operationType\": \"SQL\" 或 \"API\" 或 \"COMMAND\" 或 \"CONFIG\",\n" +
            "  \"operationContent\": 操作的具体内容(SQL语句/API地址/命令),\n" +
            "  \"description\": 操作描述,\n" +
            "  \"expectedResult\": 预期结果(如\"影响1行\"\"返回code=0\"\"服务启动\"),\n" +
            "  \"verificationNeeds\": [该操作需要验证的数据项列表,如\"表结构\"\"字段类型\"\"API参数\"\"命令参数\"]\n" +
            "}\n" +
            "只输出 JSON 数组，不要其他内容。无可执行操作则输出 []。",
            text);

        try {
            String response = dashScopeClient.chat(prompt);
            String json = extractJson(response);
            if (json == null) return Collections.emptyList();
            return mapper.readValue(json, new TypeReference<List<L3Operation>>() {});
        } catch (Exception e) {
            log.error("提取操作失败: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /** 对照已有符号表，识别缺失数据 */
    private void identifyMissingData(L3Operation op) {
        List<String> missing = new ArrayList<>();
        List<String> available = new ArrayList<>();
        String content = op.getOperationContent() == null ? "" : op.getOperationContent();
        String type = op.getOperationType() == null ? "" : op.getOperationType();

        if ("SQL".equalsIgnoreCase(type)) {
            // 检查涉及的表
            for (Map<String, Object> table : tables) {
                String tableName = (String) table.get("name");
                if (content.toLowerCase().contains(tableName.toLowerCase())) {
                    available.add("表 " + tableName + " 存在于代码索引");
                    // 但没有字段结构信息
                    missing.add("表 " + tableName + " 的字段结构（字段名、类型、约束、枚举值）");
                }
            }
            // 检查 mapper 中是否有类似 SQL
            for (Map<String, Object> m : mapperStatements) {
                String sql = (String) m.get("sql");
                if (sql != null && sqlSimilarity(content, sql)) {
                    available.add("相似 mapper: " + m.get("namespace") + "." + m.get("id"));
                    break;
                }
            }
            missing.add("SQL 执行的数据库环境信息（测试库地址/脱敏数据）");
            missing.add("WHERE 条件字段的索引情况（判断性能）");
        } else if ("API".equalsIgnoreCase(type)) {
            // 检查 API 是否存在
            for (Map<String, Object> ep : endpoints) {
                String epStr = ep.get("method") + " " + ep.get("path");
                if (content.contains(ep.get("path").toString())) {
                    available.add("端点存在: " + epStr + " → " + ep.get("handler"));
                    break;
                }
            }
            missing.add("API 请求参数的完整定义（必填字段、类型）");
            missing.add("API 返回值的完整结构（字段名、类型、含义）");
            missing.add("API 的副作用说明（是否会发短信/扣款/发消息）");
            missing.add("API 测试环境地址（生产环境不可直接测试）");
        } else if ("COMMAND".equalsIgnoreCase(type)) {
            missing.add("命令执行所需的环境（JDK 版本/依赖文件/配置文件）");
            missing.add("命令的完整参数说明（每个参数的含义和合法值）");
            missing.add("命令执行后的预期日志/端口/进程状态");
            missing.add("Docker 沙箱或测试机环境");
        } else if ("CONFIG".equalsIgnoreCase(type)) {
            // 检查配置项是否存在
            for (Map<String, Object> c : configKeys) {
                if (content.contains((String) c.get("key"))) {
                    available.add("配置项存在: " + c.get("key") + " = " + c.get("value"));
                    break;
                }
            }
            missing.add("配置项的合法值范围（枚举/正则/区间）");
            missing.add("配置修改后的生效方式（重启/热更新）");
            missing.add("配置修改的影响面（影响哪些功能）");
        }

        op.setMissingData(missing);
        op.setAvailableData(available);
    }

    private boolean sqlSimilarity(String sql1, String sql2) {
        if (sql1 == null || sql2 == null) return false;
        // 简单判断：是否包含相同的表名和操作类型
        String s1 = sql1.toLowerCase().replaceAll("\\s+", " ");
        String s2 = sql2.toLowerCase().replaceAll("\\s+", " ");
        // 计算 Jaccard 相似度
        Set<String> words1 = new HashSet<>(Arrays.asList(s1.split("[\\s,()=;]+")));
        Set<String> words2 = new HashSet<>(Arrays.asList(s2.split("[\\s,()=;]+")));
        Set<String> intersection = new HashSet<>(words1);
        intersection.retainAll(words2);
        Set<String> union = new HashSet<>(words1);
        union.addAll(words2);
        return union.isEmpty() ? false : (double) intersection.size() / union.size() > 0.5;
    }

    // ==================== Phase 2: 验证 ====================

    /**
     * 验证阶段：用户补充缺失数据后，LLM 综合判断。
     */
    public L3Report verify(String text, List<UserSupplement> supplements) {
        log.info("L3 验证阶段, 操作数: {}, 补充数据: {}",
            supplements.size(), supplements.size());

        // 重新分析
        L3Analysis analysis = analyze(text);
        List<L3Item> items = new ArrayList<>();

        for (L3Operation op : analysis.getOperations()) {
            // 找到用户对该操作的补充数据
            List<UserSupplement> opSupplements = new ArrayList<>();
            for (UserSupplement s : supplements) {
                if (s.getStep() != null && s.getStep().equals(op.getStep())) {
                    opSupplements.add(s);
                }
            }

            L3Item item = verifyOperation(op, opSupplements);
            items.add(item);
        }

        // 统计
        int passed = (int) items.stream().filter(i -> "executable".equals(i.getVerdict())).count();
        int failed = (int) items.stream().filter(i -> "will_fail".equals(i.getVerdict())).count();
        int uncertain = (int) items.stream().filter(i -> "uncertain".equals(i.getVerdict())).count();

        L3Report report = new L3Report();
        report.setText(text);
        report.setItems(items);
        report.setTotal(items.size());
        report.setPassed(passed);
        report.setFailed(failed);
        report.setUncertain(uncertain);
        report.setSummary(String.format("L3 执行验证 %d 项: %d 可执行, %d 会失败, %d 不确定",
            items.size(), passed, failed, uncertain));
        return report;
    }

    private L3Item verifyOperation(L3Operation op, List<UserSupplement> supplements) {
        L3Item item = new L3Item();
        item.setStep(op.getStep());
        item.setOperationType(op.getOperationType());
        item.setOperationContent(op.getOperationContent());
        item.setDescription(op.getDescription());
        item.setExpectedResult(op.getExpectedResult());

        // 检查是否还有未补充的缺失数据
        List<String> stillMissing = new ArrayList<>();
        if (op.getMissingData() != null) {
            Set<String> supplementedKeys = new HashSet<>();
            for (UserSupplement s : supplements) {
                if (s.getDataKey() != null) supplementedKeys.add(s.getDataKey());
            }
            for (String missing : op.getMissingData()) {
                boolean covered = false;
                for (String key : supplementedKeys) {
                    if (missing.contains(key) || key.contains(missing)) {
                        covered = true;
                        break;
                    }
                }
                if (!covered) stillMissing.add(missing);
            }
        }

        // 如果还有关键数据缺失，标记为 uncertain
        if (!stillMissing.isEmpty() && supplements.isEmpty()) {
            item.setVerdict("uncertain");
            item.setReason("缺少关键数据，无法判断: " + String.join("; ", stillMissing));
            item.setStillMissing(stillMissing);
            return item;
        }

        // LLM 综合判断
        String judgePrompt = buildJudgePrompt(op, supplements, stillMissing);
        try {
            String response = dashScopeClient.chat(judgePrompt);
            L3Judgment judgment = parseJudgment(response);
            item.setVerdict(judgment.getVerdict());
            item.setActualResult(judgment.getActualResult());
            item.setReason(judgment.getReason());
            item.setRisks(judgment.getRisks());
        } catch (Exception e) {
            item.setVerdict("uncertain");
            item.setReason("LLM 判断失败: " + e.getMessage());
        }
        item.setStillMissing(stillMissing);
        return item;
    }

    private String buildJudgePrompt(L3Operation op, List<UserSupplement> supplements, List<String> stillMissing) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是代码执行审查专家。请判断以下操作是否可以正确执行。\n\n");
        sb.append("【操作信息】\n");
        sb.append("类型: ").append(op.getOperationType()).append("\n");
        sb.append("内容: ").append(op.getOperationContent()).append("\n");
        sb.append("描述: ").append(op.getDescription()).append("\n");
        sb.append("预期结果: ").append(op.getExpectedResult()).append("\n\n");

        sb.append("【已有数据（来自代码索引）】\n");
        if (op.getAvailableData() != null && !op.getAvailableData().isEmpty()) {
            for (String a : op.getAvailableData()) sb.append("- ").append(a).append("\n");
        } else {
            sb.append("（无）\n");
        }
        sb.append("\n");

        sb.append("【用户补充数据】\n");
        if (supplements.isEmpty()) {
            sb.append("（用户未补充数据）\n");
        } else {
            for (UserSupplement s : supplements) {
                sb.append("- ").append(s.getDataKey() == null ? "" : s.getDataKey()).append(": ")
                  .append(s.getDataValue() == null ? "" : s.getDataValue()).append("\n");
            }
        }
        sb.append("\n");

        sb.append("【仍缺失的数据】\n");
        if (stillMissing.isEmpty()) {
            sb.append("（无）\n");
        } else {
            for (String m : stillMissing) sb.append("- ").append(m).append("\n");
        }
        sb.append("\n");

        sb.append("请判断该操作是否可以正确执行，以 JSON 输出：\n");
        sb.append("{\n");
        sb.append("  \"verdict\": \"executable\" 或 \"will_fail\" 或 \"uncertain\",\n");
        sb.append("  \"actualResult\": \"执行后实际会发生什么\",\n");
        sb.append("  \"reason\": \"判断理由\",\n");
        sb.append("  \"risks\": [\"风险1\", \"风险2\"]\n");
        sb.append("}\n");
        sb.append("判断标准：\n");
        sb.append("- executable: 操作可以正确执行，结果符合预期\n");
        sb.append("- will_fail: 操作会失败或产生错误结果（SQL报错/API返回错误/命令失败）\n");
        sb.append("- uncertain: 数据不足，无法判断\n");
        sb.append("只输出 JSON。");
        return sb.toString();
    }

    private L3Judgment parseJudgment(String response) {
        try {
            String json = extractJson(response);
            if (json == null) {
                L3Judgment j = new L3Judgment();
                j.setVerdict("uncertain");
                j.setReason("无法解析: " + response.substring(0, Math.min(200, response.length())));
                return j;
            }
            return mapper.readValue(json, L3Judgment.class);
        } catch (Exception e) {
            L3Judgment j = new L3Judgment();
            j.setVerdict("uncertain");
            j.setReason("解析失败: " + e.getMessage());
            return j;
        }
    }

    private String extractJson(String response) {
        if (response == null) return null;
        int startArr = response.indexOf('[');
        int startObj = response.indexOf('{');
        int start = -1;
        char endChar = 0;
        if (startArr >= 0 && (startObj < 0 || startArr < startObj)) {
            start = startArr;
            endChar = ']';
        } else if (startObj >= 0) {
            start = startObj;
            endChar = '}';
        }
        if (start < 0) return null;
        int end = response.lastIndexOf(endChar);
        if (end <= start) return null;
        return response.substring(start, end + 1);
    }

    // ==================== 数据结构 ====================

    @Data
    public static class L3Operation {
        private Integer step;
        private String operationType;      // SQL / API / COMMAND / CONFIG
        private String operationContent;   // 操作具体内容
        private String description;
        private String expectedResult;
        private List<String> verificationNeeds;
        private List<String> missingData;   // 缺失的数据
        private List<String> availableData; // 已有的数据
    }

    @Data
    public static class L3Analysis {
        private String text;
        private List<L3Operation> operations;
        private int totalOperations;
        private int totalNeeds;
        private int missingDataCount;
        private String summary;
    }

    @Data
    public static class UserSupplement {
        private Integer step;         // 对应操作步骤编号
        private String dataKey;       // 数据项名称
        private String dataValue;     // 用户补充的数据
    }

    @Data
    public static class L3Judgment {
        private String verdict;       // executable / will_fail / uncertain
        private String actualResult;
        private String reason;
        private List<String> risks;
    }

    @Data
    public static class L3Item {
        private Integer step;
        private String operationType;
        private String operationContent;
        private String description;
        private String expectedResult;
        private String verdict;       // executable / will_fail / uncertain
        private String actualResult;
        private String reason;
        private List<String> risks;
        private List<String> stillMissing;
    }

    @Data
    public static class L3Report {
        private String text;
        private List<L3Item> items;
        private int total;
        private int passed;
        private int failed;
        private int uncertain;
        private String summary;
    }
}
