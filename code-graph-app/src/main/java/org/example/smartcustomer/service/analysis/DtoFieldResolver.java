package org.example.smartcustomer.service.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

@Service
public class DtoFieldResolver {

    private final CodeIndexConfig codeIndexConfig;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DtoFieldResolver(CodeIndexConfig codeIndexConfig) {
        this.codeIndexConfig = codeIndexConfig;
    }

    public List<DtoField> resolveFields(String qualifiedClassName) {
        List<DtoField> fields = new ArrayList<>();
        try {
            String path = codeIndexConfig.getCodeIndexPath();
            if (path == null || path.isBlank()) return fields;
            File indexFile = new File(path);
            if (!indexFile.exists()) return fields;
            JsonNode root = objectMapper.readTree(indexFile);
            JsonNode classNode = findClassNode(root, qualifiedClassName);
            if (classNode == null) return fields;
            for (JsonNode fieldNode : classNode.path("fields")) {
                String name = fieldNode.path("name").asText("");
                if (name.isBlank()) continue;
                DtoField field = new DtoField();
                field.setName(name);
                field.setType(fieldNode.path("type").asText(""));
                field.setComment(firstNonBlank(
                    fieldNode.path("comment").asText(""),
                    fieldNode.path("javadoc").asText(""),
                    fieldNode.path("sourceSnippet").asText("")));
                fields.add(field);
            }
        } catch (Exception ignored) {
            return fields;
        }
        return fields;
    }

    private JsonNode findClassNode(JsonNode node, String qualifiedClassName) {
        if (node == null || node.isNull() || node.isMissingNode()) return null;
        if (node.isObject()) {
            String label = firstNonBlank(
                node.path("qualifiedName").asText(""),
                node.path("name").asText(""),
                node.path("id").asText(""));
            if (qualifiedClassName.equals(label) || label.endsWith("." + qualifiedClassName)) {
                return node;
            }
            for (JsonNode child : node) {
                JsonNode found = findClassNode(child, qualifiedClassName);
                if (found != null) return found;
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                JsonNode found = findClassNode(child, qualifiedClassName);
                if (found != null) return found;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return "";
    }

    @Data
    public static class DtoField {
        private String name;
        private String type;
        private String comment;
    }
}
