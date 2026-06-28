package com.codex.codeindex;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.search.FileTypeIndex;
import com.intellij.psi.search.GlobalSearchScope;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ConfigCatalogExporter {
    private static final Pattern CONFIG_LINE = Pattern.compile("^\\s*([A-Za-z0-9_.\\-\\[\\]]+)\\s*[:=]\\s*(.+?)\\s*$");
    private static final Pattern SPRING_VALUE = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?}");

    private final Project project;
    private final ProjectFileIndex fileIndex;
    private final PsiManager psiManager;
    private final Map<String, ConfigItem> configs = new LinkedHashMap<>();

    ConfigCatalogExporter(Project project) {
        this.project = project;
        this.fileIndex = ProjectRootManager.getInstance(project).getFileIndex();
        this.psiManager = PsiManager.getInstance(project);
    }

    String export(ProgressIndicator indicator) {
        indicator.setText("Collecting config catalog");
        scanProjectFiles(indicator);
        scanJava(indicator);
        return writeJson();
    }

    private void scanProjectFiles(ProgressIndicator indicator) {
        String basePath = project.getBasePath();
        if (basePath == null) {
            return;
        }
        Path base = Path.of(basePath);
        try (var stream = Files.walk(base)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> !isIgnored(path))
                    .forEach(path -> {
                        indicator.checkCanceled();
                        String relative = base.relativize(path).toString().replace('\\', '/');
                        String lower = relative.toLowerCase();
                        if (!lower.endsWith(".properties") && !lower.endsWith(".yml")
                                && !lower.endsWith(".yaml") && !lower.endsWith(".xml")) {
                            return;
                        }
                        String text = readFile(path);
                        if (text == null) {
                            return;
                        }
                        for (String line : text.split("\\R")) {
                            Matcher matcher = CONFIG_LINE.matcher(line);
                            if (!matcher.matches()) {
                                continue;
                            }
                            String key = matcher.group(1);
                            String value = matcher.group(2);
                            if (!isConfigKey(key) || value.length() > 500) {
                                continue;
                            }
                            ConfigItem item = config(key);
                            if (item.defaultValue == null) {
                                item.defaultValue = stripQuotes(value);
                                item.defaultValueSource = relative;
                                item.valueStatus = "candidate";
                            }
                            item.sourceFiles.add(relative);
                            item.sourceTypes.add(sourceType(relative));
                        }
                    });
        } catch (Exception ignored) {
        }
    }

    private void scanJava(ProgressIndicator indicator) {
        List<VirtualFile> javaFiles = new ArrayList<>(FileTypeIndex.getFiles(
                JavaFileType.INSTANCE,
                GlobalSearchScope.projectScope(project)
        ));
        javaFiles.sort(Comparator.comparing(VirtualFile::getPath));

        for (VirtualFile file : javaFiles) {
            indicator.checkCanceled();
            PsiFile psiFile = psiManager.findFile(file);
            if (!(psiFile instanceof PsiJavaFile javaFile) || !fileIndex.isInSourceContent(file)) {
                continue;
            }
            Document document = FileDocumentManager.getInstance().getDocument(file);
            for (PsiClass psiClass : javaFile.getClasses()) {
                scanClass(psiClass, file, document);
            }
        }
    }

    private void scanClass(PsiClass psiClass, VirtualFile file, Document document) {
        String ownerClass = classId(psiClass);
        for (PsiField field : psiClass.getFields()) {
            for (PsiAnnotation annotation : field.getAnnotations()) {
                if (!"Value".equals(shortName(annotation))) {
                    continue;
                }
                Matcher matcher = SPRING_VALUE.matcher(safeText(annotation.getText()));
                if (!matcher.find()) {
                    continue;
                }
                String key = matcher.group(1);
                ConfigItem item = config(key);
                if (item.defaultValue == null && matcher.group(2) != null) {
                    item.defaultValue = matcher.group(2);
                    item.defaultValueSource = relativePath(file);
                    item.valueStatus = "candidate";
                }
                item.sourceFiles.add(relativePath(file));
                item.sourceTypes.add("java-value-annotation");
                item.usedByMethods.addAll(accessorMethods(ownerClass, field.getName()));
            }
        }
        for (PsiMethod method : psiClass.getMethods()) {
            String text = safeText(method.getText());
            for (ConfigItem item : configs.values()) {
                if (text.contains(item.key)) {
                    item.usedByMethods.add(methodId(method));
                }
            }
        }
        for (PsiClass inner : psiClass.getInnerClasses()) {
            scanClass(inner, file, document);
        }
    }

    private ConfigItem config(String key) {
        return configs.computeIfAbsent(key, ConfigItem::new);
    }

    private String writeJson() {
        JsonWriter json = new JsonWriter();
        json.beginObject();
        json.name("schemaVersion").value("1.0");
        json.name("projectName").value(project.getName());
        json.name("projectBasePath").value(project.getBasePath());
        json.name("generatedAt").value(Instant.now().toString());
        json.name("summary").beginObject();
        json.name("configs").value(configs.size());
        json.endObject();
        json.name("configs").beginArray();
        for (ConfigItem item : configs.values()) {
            json.beginObject();
            json.name("key").value(item.key);
            json.name("description").value((String) null);
            json.name("defaultValue").value(item.defaultValue);
            json.name("defaultValueSource").value(item.defaultValueSource);
            json.name("runtimeOverridable").value(runtimeOverridable(item));
            json.name("sourceType").value(item.sourceTypes.isEmpty() ? "unknown" : String.join(",", item.sourceTypes));
            json.name("valueStatus").value(item.defaultValue == null ? "unknown" : item.valueStatus);
            json.name("usedByMethods").beginArray();
            for (String method : item.usedByMethods) json.value(method);
            json.endArray();
            json.name("sourceFiles").beginArray();
            for (String file : item.sourceFiles) json.value(file);
            json.endArray();
            json.name("affects").beginArray();
            json.endArray();
            json.endObject();
        }
        json.endArray();
        json.endObject();
        return json.toString();
    }

    private boolean runtimeOverridable(ConfigItem item) {
        for (String sourceType : item.sourceTypes) {
            if ("properties".equals(sourceType) || "yaml".equals(sourceType) || "xml".equals(sourceType)) {
                return true;
            }
        }
        return false;
    }

    private String sourceType(String file) {
        String lower = file.toLowerCase();
        if (lower.endsWith(".properties")) return "properties";
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) return "yaml";
        if (lower.endsWith(".xml")) return "xml";
        return "unknown";
    }

    private boolean isConfigKey(String key) {
        if (key == null || key.length() < 3 || key.length() > 160) {
            return false;
        }
        String lower = key.toLowerCase();
        if (Set.of("id", "name", "class", "value", "type", "ref", "key").contains(lower)) {
            return false;
        }
        return key.contains(".") || key.contains("-") || key.contains("_") || key.contains("[");
    }

    private List<String> accessorMethods(String ownerClass, String fieldName) {
        if (ownerClass == null || fieldName == null || fieldName.isBlank()) {
            return List.of();
        }
        String suffix = Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
        return List.of(
                ownerClass + "#get" + suffix + "()",
                ownerClass + "#is" + suffix + "()",
                ownerClass + "#set" + suffix + "(*)"
        );
    }

    private String methodId(PsiMethod method) {
        PsiClass containingClass = method.getContainingClass();
        String classId = classId(containingClass);
        return (classId == null ? "<unknown>" : classId) + "#" + signature(method);
    }

    private String signature(PsiMethod method) {
        StringBuilder builder = new StringBuilder();
        builder.append(method.getName()).append("(");
        PsiParameter[] parameters = method.getParameterList().getParameters();
        for (int i = 0; i < parameters.length; i++) {
            if (i > 0) builder.append(", ");
            builder.append(parameters[i].getType().getCanonicalText());
        }
        builder.append(")");
        return builder.toString();
    }

    private String classId(PsiClass psiClass) {
        if (psiClass == null) return null;
        String qualifiedName = psiClass.getQualifiedName();
        return qualifiedName == null ? psiClass.getName() : qualifiedName;
    }

    private String shortName(PsiAnnotation annotation) {
        String qualifiedName = annotation.getQualifiedName();
        if (qualifiedName == null) return safeText(annotation.getText());
        int dot = qualifiedName.lastIndexOf('.');
        return dot >= 0 ? qualifiedName.substring(dot + 1) : qualifiedName;
    }

    private String relativePath(VirtualFile file) {
        String basePath = project.getBasePath();
        if (basePath == null) return file.getPath();
        String path = file.getPath();
        String normalizedBase = basePath.replace('\\', '/');
        return path.startsWith(normalizedBase + "/") ? path.substring(normalizedBase.length() + 1) : path;
    }

    private boolean isIgnored(Path path) {
        String value = path.toString().replace('\\', '/');
        return value.contains("/target/") || value.contains("/build/") || value.contains("/.git/")
                || value.contains("/.idea/") || value.endsWith("/code_index.json")
                || value.endsWith("/system_index.json") || value.endsWith("/knowledge_graph.json")
                || value.endsWith("/intent_seed.json") || value.endsWith("/external_calls.json")
                || value.endsWith("/config_catalog.json");
    }

    private String readFile(Path path) {
        try {
            long size = Files.size(path);
            if (size > 2_000_000) return null;
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String stripQuotes(String value) {
        String text = safeText(value).trim();
        if ((text.startsWith("\"") && text.endsWith("\"")) || (text.startsWith("'") && text.endsWith("'"))) {
            return text.substring(1, text.length() - 1);
        }
        return text;
    }

    private String safeText(String value) {
        return value == null ? "" : value;
    }

    private static final class ConfigItem {
        private final String key;
        private String defaultValue;
        private String defaultValueSource;
        private String valueStatus = "unknown";
        private final Set<String> sourceTypes = new LinkedHashSet<>();
        private final Set<String> sourceFiles = new LinkedHashSet<>();
        private final Set<String> usedByMethods = new LinkedHashSet<>();

        private ConfigItem(String key) {
            this.key = key;
        }
    }
}
