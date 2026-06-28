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
import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.search.FileTypeIndex;
import com.intellij.psi.search.GlobalSearchScope;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class IntentSeedExporter {
    private static final Set<String> ENDPOINT_ANNOTATIONS = Set.of(
            "RequestMapping", "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping"
    );
    private static final Pattern STRING_LITERAL = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern SQL_TABLE = Pattern.compile("(?i)\\b(?:from|join|into|update)\\s+([`\"A-Za-z0-9_.]+)");
    private static final Pattern SPRING_VALUE = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?}");

    private final Project project;
    private final ProjectFileIndex fileIndex;
    private final PsiManager psiManager;
    private final List<EntrySeed> entries = new ArrayList<>();

    IntentSeedExporter(Project project) {
        this.project = project;
        this.fileIndex = ProjectRootManager.getInstance(project).getFileIndex();
        this.psiManager = PsiManager.getInstance(project);
    }

    String export(ProgressIndicator indicator) {
        indicator.setText("Collecting intent seeds");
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
                scanClass(psiClass, file, document, basePaths(psiClass), javadoc(psiClass));
            }
        }
        return writeJson();
    }

    private void scanClass(PsiClass psiClass, VirtualFile file, Document document, List<String> classPaths, String classJavadoc) {
        for (PsiMethod method : psiClass.getMethods()) {
            collectMethodSeeds(psiClass, method, file, document, classPaths, classJavadoc);
        }
        for (PsiClass innerClass : psiClass.getInnerClasses()) {
            scanClass(innerClass, file, document, classPaths, classJavadoc);
        }
    }

    private void collectMethodSeeds(PsiClass psiClass, PsiMethod method, VirtualFile file, Document document,
                                    List<String> classPaths, String classJavadoc) {
        boolean endpoint = false;
        for (PsiAnnotation annotation : method.getAnnotations()) {
            String shortName = shortName(annotation);
            if (!ENDPOINT_ANNOTATIONS.contains(shortName)) {
                continue;
            }
            endpoint = true;
            List<String> methodPaths = annotationPaths(annotation);
            if (methodPaths.isEmpty()) {
                methodPaths = List.of("");
            }
            String httpMethod = httpMethod(shortName, safeText(annotation.getText()));
            for (String classPath : classPaths) {
                for (String methodPath : methodPaths) {
                    String path = normalizePath(classPath, methodPath);
                    String endpointLabel = httpMethod + " " + path;
                    entries.add(buildEntry("endpoint", "endpoint:" + endpointLabel + ":" + methodId(method),
                            psiClass, method, file, document, endpointLabel, path, httpMethod, classJavadoc));
                }
            }
        }

        String internalType = internalEntryType(psiClass, method);
        if (!endpoint && internalType != null) {
            entries.add(buildEntry(internalType, internalType + ":" + methodId(method),
                    psiClass, method, file, document, null, null, null, classJavadoc));
        }
    }

    private EntrySeed buildEntry(String entryType, String entryId, PsiClass psiClass, PsiMethod method,
                                 VirtualFile file, Document document, String endpoint, String path,
                                 String httpMethod, String classJavadoc) {
        String methodText = safeText(method.getText());
        List<String> calls = collectCalls(method);
        List<String> annotations = annotations(method);
        List<String> parameterTypes = parameterTypes(method);
        List<MethodFactSeed> facts = methodFacts(method, annotations);
        Set<String> evidence = new LinkedHashSet<>();
        evidence.add(entryType.equals("endpoint") ? "endpoint" : "entryType");
        evidence.add("className");
        evidence.add("methodName");
        if (!annotations.isEmpty()) evidence.add("annotations");
        if (!parameterTypes.isEmpty()) evidence.add("parameterTypes");
        if (method.getReturnType() != null) evidence.add("returnType");
        if (!calls.isEmpty()) evidence.add("calledMethods");
        if (!javadoc(method).isBlank() || !safeText(classJavadoc).isBlank()) evidence.add("javadoc");

        Set<String> relatedTables = collectTables(methodText);
        Set<String> relatedConfigs = collectConfigs(methodText);
        if (!relatedTables.isEmpty()) evidence.add("relatedTables");
        if (!relatedConfigs.isEmpty()) evidence.add("relatedConfigs");

        return new EntrySeed(
                entryId,
                entryType,
                methodId(method),
                classId(psiClass),
                method.getName(),
                endpoint,
                path,
                httpMethod,
                relativePath(file),
                lineOrNull(method, document),
                annotations,
                joinText(javadoc(method), classJavadoc),
                parameterTypes,
                method.getReturnType() == null ? null : method.getReturnType().getCanonicalText(),
                abbreviate(methodText, 1200),
                calls,
                new ArrayList<>(relatedTables),
                new ArrayList<>(relatedConfigs),
                facts,
                tokenHints(psiClass, method, endpoint, path, parameterTypes),
                new ArrayList<>(evidence)
        );
    }

    private String internalEntryType(PsiClass psiClass, PsiMethod method) {
        for (PsiAnnotation annotation : method.getAnnotations()) {
            String name = shortName(annotation);
            if ("Scheduled".equals(name)) {
                return "scheduled-job";
            }
            if (isListenerAnnotation(name)) {
                return "mq-consumer";
            }
            if ("Async".equals(name)) {
                return "service";
            }
        }
        String className = safeText(classId(psiClass)).toLowerCase();
        String methodName = safeText(method.getName()).toLowerCase();
        if ((className.contains("publisher") || className.contains("producer")) && methodName.matches(".*(send|publish|push).*")) {
            return "mq-producer";
        }
        if ((className.contains("service") || className.contains("facade") || className.contains("manager"))
                && method.getModifierList().hasModifierProperty("public")
                && methodName.matches(".*(query|qry|search|find|get|sync|stock|refund|pay|send|submit|create|update|delete).*")) {
            return "service";
        }
        return null;
    }

    private List<String> collectCalls(PsiMethod method) {
        List<String> calls = new ArrayList<>();
        method.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@org.jetbrains.annotations.NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                PsiReferenceExpression methodExpression = expression.getMethodExpression();
                PsiMethod resolved = expression.resolveMethod();
                PsiExpression qualifier = methodExpression.getQualifierExpression();
                String label = resolved == null ? null : methodId(resolved);
                if (label == null) {
                    label = qualifier == null
                            ? methodExpression.getReferenceName()
                            : qualifier.getText() + "." + methodExpression.getReferenceName();
                }
                if (label != null && calls.size() < 40) {
                    calls.add(label);
                }
            }
        });
        return dedupe(calls);
    }

    private List<MethodFactSeed> methodFacts(PsiMethod method, List<String> annotations) {
        List<MethodFactSeed> facts = new ArrayList<>();
        for (String annotation : annotations) {
            if (annotation.startsWith("@Transactional")) {
                facts.add(new MethodFactSeed("transaction", "transaction", "Transactional"));
            } else if (annotation.startsWith("@Scheduled")) {
                facts.add(new MethodFactSeed("scheduled-job", "scheduled", "Scheduled"));
            } else if (annotation.startsWith("@Async")) {
                facts.add(new MethodFactSeed("async", "async", "Async"));
            } else if (annotation.contains("Listener") || annotation.contains("Kafka") || annotation.contains("Rabbit")
                    || annotation.contains("RocketMQ") || annotation.contains("StreamListener")) {
                facts.add(new MethodFactSeed("mq", "consume", annotation));
            }
        }
        String lower = safeText(method.getText()).toLowerCase();
        if (lower.contains("send(") || lower.contains("syncsend(") || lower.contains("asyncsend(") || lower.contains("convertandsend(")) {
            facts.add(new MethodFactSeed("mq", "publish", method.getName()));
        }
        if (lower.contains("dubbo") || lower.contains("rpc") || lower.contains("feign") || lower.contains("thrift")) {
            facts.add(new MethodFactSeed("rpc", "rpc-or-sdk-call", method.getName()));
        }
        return facts;
    }

    private Set<String> collectTables(String text) {
        Set<String> tables = new LinkedHashSet<>();
        Matcher matcher = SQL_TABLE.matcher(safeText(text));
        while (matcher.find()) {
            String table = matcher.group(1).replace("`", "").replace("\"", "");
            if (!table.contains("$") && table.length() >= 2 && table.length() <= 120) {
                tables.add(table);
            }
        }
        return tables;
    }

    private Set<String> collectConfigs(String text) {
        Set<String> configs = new LinkedHashSet<>();
        Matcher matcher = SPRING_VALUE.matcher(safeText(text));
        while (matcher.find()) {
            configs.add(matcher.group(1));
        }
        return configs;
    }

    private List<String> tokenHints(PsiClass psiClass, PsiMethod method, String endpoint, String path, List<String> parameterTypes) {
        List<String> tokens = new ArrayList<>();
        tokens.addAll(splitTokens(classId(psiClass)));
        tokens.addAll(splitTokens(method.getName()));
        tokens.addAll(splitTokens(endpoint));
        tokens.addAll(splitTokens(path));
        // 加入 javadoc 中文分词：让下游脚本能从 tokenHints 拿到中文业务词
        tokens.addAll(splitTokens(javadoc(method)));
        // 加入所有注解文本（含 @TSPServiceInfo description、@ApiOperation value 等任意注解的中文内容）
        for (PsiAnnotation annotation : method.getAnnotations()) {
            tokens.addAll(splitTokens(annotation.getText()));
        }
        for (String parameterType : parameterTypes) {
            tokens.addAll(splitTokens(parameterType));
        }
        if (method.getReturnType() != null) {
            tokens.addAll(splitTokens(method.getReturnType().getCanonicalText()));
        }
        return dedupe(tokens);
    }

    private List<String> splitTokens(String value) {
        String normalized = safeText(value).replaceAll("([a-z0-9])([A-Z])", "$1 $2");
        String[] parts = normalized.split("[^A-Za-z0-9\\u4e00-\\u9fa5]+");
        List<String> tokens = new ArrayList<>();
        for (String part : parts) {
            String token = part.trim().toLowerCase();
            if (token.length() > 1) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private String writeJson() {
        JsonWriter json = new JsonWriter();
        json.beginObject();
        json.name("schemaVersion").value("0.1.0");
        json.name("projectName").value(project.getName());
        json.name("projectBasePath").value(project.getBasePath());
        json.name("generatedAt").value(Instant.now().toString());
        json.name("summary").beginObject();
        json.name("entries").value(entries.size());
        json.name("byEntryType").beginObject();
        for (String type : entryTypes()) {
            json.name(type).value((int) entries.stream().filter(entry -> type.equals(entry.entryType)).count());
        }
        json.endObject();
        json.endObject();
        json.name("entries").beginArray();
        for (EntrySeed entry : entries) {
            writeEntry(json, entry);
        }
        json.endArray();
        json.endObject();
        return json.toString();
    }

    private Set<String> entryTypes() {
        Set<String> types = new LinkedHashSet<>();
        for (EntrySeed entry : entries) {
            types.add(entry.entryType);
        }
        return types;
    }

    private void writeEntry(JsonWriter json, EntrySeed entry) {
        json.beginObject();
        json.name("entryId").value(entry.entryId);
        json.name("entryType").value(entry.entryType);
        json.name("methodLabel").value(entry.methodLabel);
        json.name("className").value(entry.className);
        json.name("methodName").value(entry.methodName);
        json.name("endpoint").value(entry.endpoint);
        json.name("path").value(entry.path);
        json.name("httpMethod").value(entry.httpMethod);
        json.name("file").value(entry.file);
        json.name("line").value(entry.line);
        writeStringArray(json, "annotations", entry.annotations);
        json.name("javadoc").value(entry.javadoc);
        writeStringArray(json, "parameterTypes", entry.parameterTypes);
        json.name("returnType").value(entry.returnType);
        json.name("sourceSnippet").value(entry.sourceSnippet);
        writeStringArray(json, "calledMethods", entry.calledMethods);
        writeStringArray(json, "relatedTables", entry.relatedTables);
        writeStringArray(json, "relatedConfigs", entry.relatedConfigs);
        json.name("methodFacts").beginArray();
        for (MethodFactSeed fact : entry.methodFacts) {
            json.beginObject();
            json.name("type").value(fact.type);
            json.name("subtype").value(fact.subtype);
            json.name("name").value(fact.name);
            json.endObject();
        }
        json.endArray();
        writeStringArray(json, "tokenHints", entry.tokenHints);
        writeStringArray(json, "evidenceSources", entry.evidenceSources);
        json.endObject();
    }

    private void writeStringArray(JsonWriter json, String name, List<String> values) {
        json.name(name).beginArray();
        for (String value : values) {
            json.value(value);
        }
        json.endArray();
    }

    private List<String> basePaths(PsiClass psiClass) {
        List<String> paths = new ArrayList<>();
        paths.add("");
        for (PsiAnnotation annotation : psiClass.getAnnotations()) {
            if ("RequestMapping".equals(shortName(annotation))) {
                paths.addAll(annotationPaths(annotation));
            }
        }
        return paths;
    }

    private List<String> annotationPaths(PsiAnnotation annotation) {
        List<String> paths = new ArrayList<>();
        Matcher matcher = STRING_LITERAL.matcher(safeText(annotation.getText()));
        while (matcher.find()) {
            paths.add(matcher.group(1));
        }
        return paths;
    }

    private List<String> annotations(PsiMethod method) {
        List<String> annotations = new ArrayList<>();
        for (PsiAnnotation annotation : method.getAnnotations()) {
            annotations.add(abbreviate(annotation.getText(), 300));
        }
        return annotations;
    }

    private List<String> parameterTypes(PsiMethod method) {
        List<String> parameters = new ArrayList<>();
        for (PsiParameter parameter : method.getParameterList().getParameters()) {
            parameters.add(parameter.getType().getCanonicalText());
        }
        return parameters;
    }

    private String javadoc(PsiClass psiClass) {
        PsiDocComment comment = psiClass.getDocComment();
        return comment == null ? "" : cleanDoc(comment.getText());
    }

    private String javadoc(PsiMethod method) {
        PsiDocComment comment = method.getDocComment();
        return comment == null ? "" : cleanDoc(comment.getText());
    }

    private String cleanDoc(String text) {
        return safeText(text)
                .replaceAll("(?s)/\\*\\*", "")
                .replaceAll("\\*/", "")
                .replaceAll("(?m)^\\s*\\*", "")
                .replaceAll("@\\w+.*", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String joinText(String first, String second) {
        if (!safeText(first).isBlank()) {
            return first;
        }
        return safeText(second);
    }

    private boolean isListenerAnnotation(String name) {
        return name.endsWith("Listener") || name.contains("Kafka") || name.contains("Rabbit")
                || name.contains("RocketMQ") || name.contains("StreamListener") || name.contains("JmsListener");
    }

    private String httpMethod(String annotation, String text) {
        return switch (annotation) {
            case "GetMapping" -> "GET";
            case "PostMapping" -> "POST";
            case "PutMapping" -> "PUT";
            case "DeleteMapping" -> "DELETE";
            case "PatchMapping" -> "PATCH";
            default -> {
                String upper = text.toUpperCase();
                if (upper.contains("REQUESTMETHOD.POST")) yield "POST";
                if (upper.contains("REQUESTMETHOD.PUT")) yield "PUT";
                if (upper.contains("REQUESTMETHOD.DELETE")) yield "DELETE";
                if (upper.contains("REQUESTMETHOD.PATCH")) yield "PATCH";
                if (upper.contains("REQUESTMETHOD.GET")) yield "GET";
                yield "ANY";
            }
        };
    }

    private String normalizePath(String classPath, String methodPath) {
        String combined = safeText(classPath) + "/" + safeText(methodPath);
        combined = combined.replaceAll("/+", "/");
        if (!combined.startsWith("/")) {
            combined = "/" + combined;
        }
        return combined.length() > 1 && combined.endsWith("/") ? combined.substring(0, combined.length() - 1) : combined;
    }

    private String shortName(PsiAnnotation annotation) {
        String qualifiedName = annotation.getQualifiedName();
        if (qualifiedName == null) {
            return safeText(annotation.getText());
        }
        int dot = qualifiedName.lastIndexOf('.');
        return dot >= 0 ? qualifiedName.substring(dot + 1) : qualifiedName;
    }

    private String classId(PsiClass psiClass) {
        if (psiClass == null) {
            return null;
        }
        String qualifiedName = psiClass.getQualifiedName();
        return qualifiedName == null ? psiClass.getName() : qualifiedName;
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
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(parameters[i].getType().getCanonicalText());
        }
        builder.append(")");
        return builder.toString();
    }

    private Integer lineOrNull(PsiElement element, Document document) {
        TextRange range = element.getTextRange();
        if (document == null || range == null) {
            return null;
        }
        return document.getLineNumber(range.getStartOffset()) + 1;
    }

    private String relativePath(VirtualFile file) {
        String basePath = project.getBasePath();
        if (basePath == null) {
            return file.getPath();
        }
        String path = file.getPath();
        String normalizedBase = basePath.replace('\\', '/');
        return path.startsWith(normalizedBase + "/") ? path.substring(normalizedBase.length() + 1) : path;
    }

    private <T> List<T> dedupe(List<T> values) {
        return new ArrayList<>(new LinkedHashSet<>(values));
    }

    private String abbreviate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "...";
    }

    private String safeText(String value) {
        return value == null ? "" : value;
    }

    private record EntrySeed(String entryId, String entryType, String methodLabel, String className, String methodName,
                             String endpoint, String path, String httpMethod, String file, Integer line,
                             List<String> annotations, String javadoc, List<String> parameterTypes, String returnType,
                             String sourceSnippet, List<String> calledMethods, List<String> relatedTables,
                             List<String> relatedConfigs, List<MethodFactSeed> methodFacts, List<String> tokenHints,
                             List<String> evidenceSources) {
    }

    private record MethodFactSeed(String type, String subtype, String name) {
    }
}
