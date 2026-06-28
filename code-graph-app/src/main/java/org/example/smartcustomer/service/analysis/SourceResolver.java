package org.example.smartcustomer.service.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Service
public class SourceResolver {

    private final CodeIndexConfig codeIndexConfig;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SourceResolver(CodeIndexConfig codeIndexConfig) {
        this.codeIndexConfig = codeIndexConfig;
    }

    public String resolveMethodSource(String methodLabel) {
        try {
            String path = codeIndexConfig.getCodeIndexPath();
            if (path == null || path.isBlank()) return null;
            File indexFile = new File(path);
            if (!indexFile.exists()) return null;

            JsonNode root = objectMapper.readTree(indexFile);
            SourceLocation location = findSourceLocation(root, methodLabel);
            if (location == null) return null;

            if (location.file != null && location.startLine > 0 && location.endLine >= location.startLine) {
                String projectBasePath = root.path("projectBasePath").asText(indexFile.getParent());
                Path sourcePath = Path.of(location.file);
                if (!sourcePath.isAbsolute()) {
                    sourcePath = Path.of(projectBasePath).resolve(location.file);
                }
                if (Files.exists(sourcePath)) {
                    List<String> lines = Files.readAllLines(sourcePath);
                    int start = Math.max(0, location.startLine - 1);
                    int end = Math.min(lines.size(), location.endLine);
                    if (start < end) {
                        return String.join("\n", lines.subList(start, end));
                    }
                }
            }

            return location.sourceSnippet == null || location.sourceSnippet.isBlank()
                ? null : location.sourceSnippet;
        } catch (Exception e) {
            return null;
        }
    }

    private SourceLocation findSourceLocation(JsonNode node, String methodLabel) {
        if (node == null || node.isNull() || node.isMissingNode()) return null;
        if (node.isObject()) {
            String label = firstNonBlank(
                node.path("methodLabel").asText(""),
                node.path("label").asText(""),
                node.path("id").asText(""));
            if (matchesMethod(label, methodLabel)) {
                SourceLocation location = new SourceLocation();
                location.file = node.path("file").asText(null);
                location.startLine = node.path("startLine").asInt(-1);
                location.endLine = node.path("endLine").asInt(-1);
                location.sourceSnippet = node.path("sourceSnippet").asText(null);
                return location;
            }
            for (JsonNode child : node) {
                SourceLocation found = findSourceLocation(child, methodLabel);
                if (found != null) return found;
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                SourceLocation found = findSourceLocation(child, methodLabel);
                if (found != null) return found;
            }
        }
        return null;
    }

    /**
     * 方法标签匹配：支持精确匹配和前缀匹配。
     * LLM 返回的方法名可能不含参数（如 "com.xxx.Service#method"），
     * 而 code_index 里的是含参数的（如 "com.xxx.Service#method(Arg)"），
     * 此时用前缀匹配（label 以 methodLabel + "(" 开头，或 label.equals(methodLabel)）。
     */
    private boolean matchesMethod(String label, String methodLabel) {
        if (methodLabel.equals(label)) return true;
        if (label == null || label.isBlank()) return false;
        // 前缀匹配：methodLabel 不含参数时，label 以 methodLabel + "(" 开头
        if (!methodLabel.contains("(") && label.startsWith(methodLabel + "(")) return true;
        // 反向：label 不含参数时，methodLabel 以 label + "(" 开头
        if (!label.contains("(") && methodLabel.startsWith(label + "(")) return true;
        return false;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return "";
    }

    private static class SourceLocation {
        private String file;
        private int startLine;
        private int endLine;
        private String sourceSnippet;
    }
}
