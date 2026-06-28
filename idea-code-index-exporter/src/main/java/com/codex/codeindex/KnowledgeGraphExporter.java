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
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiImportList;
import com.intellij.psi.PsiImportStatementBase;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiType;
import com.intellij.psi.javadoc.PsiDocComment;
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

final class KnowledgeGraphExporter {
    private static final Set<String> ENDPOINT_ANNOTATIONS = Set.of(
            "RequestMapping", "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping"
    );
    private static final Pattern STRING_LITERAL = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern CONFIG_LINE = Pattern.compile("^\\s*([A-Za-z0-9_.\\-\\[\\]]+)\\s*[:=]\\s*(.+?)\\s*$");
    private static final Pattern SPRING_VALUE = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?}");
    private static final Pattern SQL_TABLE = Pattern.compile("(?i)\\b(?:from|join|into|update)\\s+([`\"A-Za-z0-9_.]+)");
    private static final Pattern POM_DEPENDENCY = Pattern.compile(
            "<dependency>[\\s\\S]*?<groupId>(.*?)</groupId>[\\s\\S]*?<artifactId>(.*?)</artifactId>[\\s\\S]*?(?:<version>(.*?)</version>)?[\\s\\S]*?</dependency>"
    );
    /** 通用注解属性提取正则：匹配 key="value" 形式的字符串属性 */
    private static final Pattern ANNOTATION_PROPERTY = Pattern.compile("(\\w+)\\s*=\\s*\"((?:\\\\.|[^\"\\\\])*)\"");

    private final Project project;
    private final ProjectFileIndex fileIndex;
    private final PsiManager psiManager;
    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final Map<String, Edge> edges = new LinkedHashMap<>();
    private final Map<String, MethodInfo> methods = new LinkedHashMap<>();
    private final Map<String, ConfigInfo> configs = new LinkedHashMap<>();

    KnowledgeGraphExporter(Project project) {
        this.project = project;
        this.fileIndex = ProjectRootManager.getInstance(project).getFileIndex();
        this.psiManager = PsiManager.getInstance(project);
    }

    String export(ProgressIndicator indicator) {
        indicator.setText("Collecting knowledge graph");
        addNode(projectNode(), "Project", project.getName());
        List<VirtualFile> javaFiles = javaFiles();
        collectMethodIds(indicator, javaFiles);
        scanJava(indicator, javaFiles);
        scanProjectFiles(indicator);
        linkConfigsToMethods();
        return writeJson();
    }

    private List<VirtualFile> javaFiles() {
        List<VirtualFile> javaFiles = new ArrayList<>(FileTypeIndex.getFiles(
                JavaFileType.INSTANCE,
                GlobalSearchScope.projectScope(project)
        ));
        javaFiles.sort(Comparator.comparing(VirtualFile::getPath));
        return javaFiles;
    }

    private void collectMethodIds(ProgressIndicator indicator, List<VirtualFile> javaFiles) {
        for (VirtualFile file : javaFiles) {
            indicator.checkCanceled();
            PsiFile psiFile = psiManager.findFile(file);
            if (!(psiFile instanceof PsiJavaFile javaFile) || !fileIndex.isInSourceContent(file)) {
                continue;
            }
            for (PsiClass psiClass : javaFile.getClasses()) {
                collectClassMethodIds(psiClass, file);
            }
        }
    }

    private void collectClassMethodIds(PsiClass psiClass, VirtualFile file) {
        for (PsiMethod method : psiClass.getMethods()) {
            methods.put(methodId(method), new MethodInfo(methodId(method), classId(psiClass), relativePath(file)));
        }
        for (PsiClass inner : psiClass.getInnerClasses()) {
            collectClassMethodIds(inner, file);
        }
    }

    private void scanJava(ProgressIndicator indicator, List<VirtualFile> javaFiles) {
        for (VirtualFile file : javaFiles) {
            indicator.checkCanceled();
            PsiFile psiFile = psiManager.findFile(file);
            if (!(psiFile instanceof PsiJavaFile javaFile) || !fileIndex.isInSourceContent(file)) {
                continue;
            }
            Document document = FileDocumentManager.getInstance().getDocument(file);
            String fileId = nodeId("File", relativePath(file));
            addNode(fileId, "File", relativePath(file));
            addEdge(projectNode(), fileId, "CONTAINS_FILE", null, null, 1.0);
            collectImports(javaFile, fileId, document);
            for (PsiClass psiClass : javaFile.getClasses()) {
                scanClass(psiClass, file, document, fileId, basePaths(psiClass));
            }
        }
    }

    private void collectImports(PsiJavaFile javaFile, String fileId, Document document) {
        PsiImportList importList = javaFile.getImportList();
        if (importList == null) {
            return;
        }
        for (PsiImportStatementBase importStatement : importList.getAllImportStatements()) {
            String imported = safeText(importStatement.getImportReference() == null
                    ? importStatement.getText()
                    : importStatement.getImportReference().getQualifiedName());
            if (imported.isBlank()) {
                continue;
            }
            String importNode = nodeId("Import", imported);
            addNode(importNode, "Import", imported);
            addEdge(fileId, importNode, "IMPORTS", importStatement.getText(), lineOrNull(importStatement, document), 0.9);
        }
    }

    private void scanClass(PsiClass psiClass, VirtualFile file, Document document, String fileId, List<String> classPaths) {
        String className = classId(psiClass);
        String classType = classNodeType(psiClass);
        String classNode = nodeId(classType, className);
        addNode(classNode, classType, className);
        addEdge(fileId, classNode, "CONTAINS_CLASS", null, null, 1.0);
        collectClassRelations(psiClass, classNode, document);
        collectValueAnnotations(psiClass, file);
        collectFields(psiClass, file, document, classNode);
        for (PsiMethod method : psiClass.getMethods()) {
            scanMethod(psiClass, method, file, document, classNode, classPaths);
        }
        for (PsiClass inner : psiClass.getInnerClasses()) {
            scanClass(inner, file, document, fileId, classPaths);
        }
    }

    private void collectClassRelations(PsiClass psiClass, String classNode, Document document) {
        for (PsiAnnotation annotation : psiClass.getAnnotations()) {
            addAnnotationEdge(classNode, annotation, lineOrNull(annotation, document));
        }
        PsiClass superClass = psiClass.getSuperClass();
        if (superClass != null && !"java.lang.Object".equals(superClass.getQualifiedName())) {
            String targetType = classNodeType(superClass);
            String targetNode = nodeId(targetType, classId(superClass));
            addNode(targetNode, targetType, classId(superClass));
            addEdge(classNode, targetNode, "EXTENDS", null, lineOrNull(psiClass, document), 0.95);
        }
        for (PsiClass anInterface : psiClass.getInterfaces()) {
            String targetNode = nodeId("Interface", classId(anInterface));
            addNode(targetNode, "Interface", classId(anInterface));
            addEdge(classNode, targetNode, "IMPLEMENTS", null, lineOrNull(psiClass, document), 0.95);
        }
    }

    private void collectFields(PsiClass psiClass, VirtualFile file, Document document, String classNode) {
        for (PsiField field : psiClass.getFields()) {
            String fieldLabel = classId(psiClass) + "#" + field.getName();
            String fieldNode = nodeId("Field", fieldLabel);
            Map<String, String> properties = new LinkedHashMap<>();
            properties.put("type", field.getType().getCanonicalText());
            properties.put("file", relativePath(file));
            addNode(fieldNode, "Field", fieldLabel, properties);
            addEdge(classNode, fieldNode, "DECLARES_FIELD", field.getName(), lineOrNull(field, document), 1.0);
            addTypeEdge(fieldNode, field.getType(), "TYPE_OF", lineOrNull(field, document));
            for (PsiAnnotation annotation : field.getAnnotations()) {
                addAnnotationEdge(fieldNode, annotation, lineOrNull(annotation, document));
            }
        }
    }

    private void scanMethod(PsiClass psiClass, PsiMethod method, VirtualFile file, Document document, String classNode, List<String> classPaths) {
        String methodId = methodId(method);
        String methodNode = nodeId("Method", methodId);
        addNode(methodNode, "Method", methodId, methodProperties(psiClass, method, null, List.of(), List.of(), List.of()));
        addEdge(classNode, methodNode, "CONTAINS_METHOD", null, null, 1.0);
        collectMethodSignature(method, document, methodNode);
        collectEndpoints(psiClass, method, file, document, classPaths);
        collectAop(method, file, document);
        collectAsyncAnnotations(method, file, document);
        collectMethodFacts(method, file, document);
        collectCalls(method, document);
    }

    private void collectMethodSignature(PsiMethod method, Document document, String methodNode) {
        for (PsiAnnotation annotation : method.getAnnotations()) {
            addAnnotationEdge(methodNode, annotation, lineOrNull(annotation, document));
        }
        for (PsiParameter parameter : method.getParameterList().getParameters()) {
            String parameterLabel = methodId(method) + ":" + parameter.getName();
            String parameterNode = nodeId("Parameter", parameterLabel);
            Map<String, String> properties = new LinkedHashMap<>();
            properties.put("name", safeText(parameter.getName()));
            properties.put("type", parameter.getType().getCanonicalText());
            addNode(parameterNode, "Parameter", parameterLabel, properties);
            addEdge(methodNode, parameterNode, "HAS_PARAMETER", parameter.getName(), lineOrNull(parameter, document), 1.0);
            addTypeEdge(parameterNode, parameter.getType(), "TYPE_OF", lineOrNull(parameter, document));
            for (PsiAnnotation annotation : parameter.getAnnotations()) {
                addAnnotationEdge(parameterNode, annotation, lineOrNull(annotation, document));
            }
        }
        PsiType returnType = method.getReturnType();
        if (returnType != null) {
            addTypeEdge(methodNode, returnType, "RETURNS", lineOrNull(method, document));
        }
    }

    private void collectCalls(PsiMethod owner, Document document) {
        String ownerMethod = methodId(owner);
        String ownerNode = nodeId("Method", ownerMethod);
        owner.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@org.jetbrains.annotations.NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                PsiReferenceExpression methodExpression = expression.getMethodExpression();
                PsiMethod resolved = expression.resolveMethod();
                PsiExpression qualifier = methodExpression.getQualifierExpression();
                String methodName = methodExpression.getReferenceName();
                Integer line = lineOrNull(expression, document);
                String targetMethod = resolved == null ? null : methodId(resolved);
                if (targetMethod != null && methods.containsKey(targetMethod)) {
                    addEdge(ownerNode, nodeId("Method", targetMethod), "CALLS", methodName, line, 0.92);
                    return;
                }
                String asyncTarget = inferAsyncDispatchTarget(methodName, qualifier == null ? null : qualifier.getText());
                if (asyncTarget != null) {
                    addEdge(ownerNode, nodeId("Method", asyncTarget), "ASYNC_DISPATCH", methodName, line, 0.72);
                    return;
                }
                if (targetMethod != null && isExternalCodeCall(targetMethod, qualifier == null ? null : qualifier.getText(), methodName)) {
                    String externalNode = nodeId("ExternalApi", targetMethod);
                    addNode(externalNode, "ExternalApi", targetMethod);
                    addEdge(ownerNode, externalNode, externalEdgeType(targetMethod), methodName, line, 0.72);
                    return;
                }
                if (targetMethod == null && methodName != null) {
                    String unknownNode = nodeId("UnknownValue", ownerMethod + ":" + methodName + ":" + line);
                    addNode(unknownNode, "UnknownValue", methodName);
                    addEdge(ownerNode, unknownNode, "HAS_UNKNOWN_VALUE", methodName, line, 0.35);
                }
            }
        });
    }

    private void collectEndpoints(PsiClass psiClass, PsiMethod method, VirtualFile file, Document document, List<String> classPaths) {
        // 通用提取：从方法的所有注解中提取 key="value" 字符串属性，不针对特定注解
        Map<String, String> endpointProps = new LinkedHashMap<>();
        String methodJavadoc = javadoc(method);
        if (!methodJavadoc.isBlank()) {
            endpointProps.put("javadoc", methodJavadoc);
        }
        for (PsiAnnotation annotation : method.getAnnotations()) {
            extractAnnotationProperties(safeText(annotation.getText()), endpointProps);
        }

        for (PsiAnnotation annotation : method.getAnnotations()) {
            String shortName = shortName(annotation);
            if (!ENDPOINT_ANNOTATIONS.contains(shortName)) {
                continue;
            }
            List<String> methodPaths = annotationPaths(annotation);
            if (methodPaths.isEmpty()) {
                methodPaths = List.of("");
            }
            for (String classPath : classPaths) {
                for (String methodPath : methodPaths) {
                    String endpoint = httpMethod(shortName, safeText(annotation.getText())) + " " + normalizePath(classPath, methodPath);
                    String endpointNode = nodeId("Endpoint", endpoint + " " + methodId(method));
                    endpointProps.put("semanticDocument", methodProperties(psiClass, method, endpoint, List.of(), List.of(), List.of())
                            .get("semanticDocument"));
                    addNode(endpointNode, "Endpoint", endpoint, endpointProps.isEmpty() ? null : endpointProps);
                    addEdge(projectNode(), endpointNode, "EXPOSES", null, lineOrNull(annotation, document), 1.0);
                    addEdge(endpointNode, nodeId("Method", methodId(method)), "HANDLED_BY", null, lineOrNull(method, document), 1.0);
                }
            }
        }
    }

    /** 通用注解属性提取：从注解文本中提取所有 key="value" 字符串对，不针对特定注解 */
    private void extractAnnotationProperties(String annotationText, Map<String, String> props) {
        if (annotationText == null || annotationText.isBlank()) return;
        Matcher matcher = ANNOTATION_PROPERTY.matcher(annotationText);
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = matcher.group(2);
            if (value != null && !value.isBlank() && !props.containsKey(key)) {
                props.put(key, value);
            }
        }
    }

    private void collectAop(PsiMethod method, VirtualFile file, Document document) {
        for (PsiAnnotation annotation : method.getAnnotations()) {
            String name = shortName(annotation);
            if ("HystrixCommand".equals(name)) {
                addAop(method, "around", "com.netflix.hystrix.contrib.javanica.aop.aspectj.HystrixCommandAspect", "@HystrixCommand", file, lineOrNull(annotation, document), 0.8);
            } else if ("TspMethod".equals(name)) {
                addAop(method, "around", "TSP/AOP framework", "@TspMethod", file, lineOrNull(annotation, document), 0.7);
            } else if ("Transactional".equals(name)) {
                addAop(method, "around", "org.springframework.transaction.interceptor.TransactionInterceptor", "@Transactional", file, lineOrNull(annotation, document), 0.75);
            }
        }
    }

    private void collectAsyncAnnotations(PsiMethod method, VirtualFile file, Document document) {
        String owner = nodeId("Method", methodId(method));
        for (PsiAnnotation annotation : method.getAnnotations()) {
            String name = shortName(annotation);
            Integer line = lineOrNull(annotation, document);
            if ("Async".equals(name)) {
                String asyncNode = nodeId("ThreadPool", "Spring @Async:" + methodId(method));
                addNode(asyncNode, "ThreadPool", "Spring @Async");
                addEdge(owner, asyncNode, "ASYNC_METHOD", "@Async", line, 0.85);
            } else if ("Scheduled".equals(name)) {
                String scheduledNode = nodeId("ScheduledJob", methodId(method));
                addNode(scheduledNode, "ScheduledJob", methodId(method));
                addEdge(scheduledNode, owner, "SCHEDULED_ENTRY", "@Scheduled", line, 0.9);
            } else if (isListenerAnnotation(name)) {
                String mqNode = nodeId("MQTopic", firstStringLiteral(annotation.getText()) == null ? methodId(method) : firstStringLiteral(annotation.getText()));
                addNode(mqNode, "MQTopic", firstStringLiteral(annotation.getText()) == null ? "unknown-listener-topic" : firstStringLiteral(annotation.getText()));
                addEdge(mqNode, owner, "CONSUMES_MQ", "@" + name, line, 0.75);
            }
        }
    }

    private void collectMethodFacts(PsiMethod method, VirtualFile file, Document document) {
        String owner = nodeId("Method", methodId(method));
        List<KnowledgeGraphSemantics.TableAccess> tableAccesses = KnowledgeGraphSemantics.extractTableAccesses(method.getText());
        List<String> readTables = new ArrayList<>();
        List<String> writeTables = new ArrayList<>();
        List<String> semanticTags = semanticTags(method, tableAccesses);
        for (KnowledgeGraphSemantics.TableAccess access : tableAccesses) {
            String tableNode = nodeId("Table", access.table());
            addNode(tableNode, "Table", access.table());
            addEdge(owner, tableNode, access.edgeType(), "sql", lineOrNull(method, document), 0.72, "RULE_INFERRED", "sql-operation", "RULE_INFERRED");
            if ("READS_TABLE".equals(access.edgeType())) {
                readTables.add(access.table());
            } else if ("WRITES_TABLE".equals(access.edgeType())) {
                writeTables.add(access.table());
            }
        }
        KnowledgeGraphSemantics.OperationProfile profile = KnowledgeGraphSemantics.profileOperation(method.getName(), tableAccesses);
        if (profile.nameIntent() != null) {
            semanticTags.add("name-intent-" + profile.nameIntent().toLowerCase());
        }
        if (profile.actualIntent() != null) {
            semanticTags.add("actual-intent-" + profile.actualIntent().toLowerCase());
        }
        if (profile.conflict()) {
            semanticTags.add("name-actual-intent-conflict");
        }
        for (String tag : dedupe(semanticTags)) {
            addSemanticTag(owner, tag, lineOrNull(method, document));
        }
        addNode(owner, "Method", methodId(method), methodProperties(method.getContainingClass(), method, null,
                dedupe(readTables), dedupe(writeTables), dedupe(semanticTags)));
        method.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@org.jetbrains.annotations.NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                String text = safeText(expression.getText());
                String lower = text.toLowerCase();
                String methodName = expression.getMethodExpression().getReferenceName();
                Integer line = lineOrNull(expression, document);
                if (methodName == null) {
                    return;
                }
                if (isRedisCall(methodName, lower)) {
                    String redisNode = nodeId("RedisOperation", methodId(method) + ":" + methodName + ":" + line);
                    addNode(redisNode, "RedisOperation", methodName);
                    addEdge(owner, redisNode, "USES_REDIS", methodName, line, 0.65);
                    addSemanticTag(owner, "cache-access", line);
                }
                if (isAsyncCall(methodName, lower)) {
                    String threadNode = nodeId("ThreadPool", expression.getMethodExpression().getText());
                    addNode(threadNode, "ThreadPool", expression.getMethodExpression().getText());
                    addEdge(owner, threadNode, "SUBMITS_ASYNC", methodName, line, 0.6);
                    addSemanticTag(owner, "async", line);
                    String lambdaTarget = firstProjectCallTarget(expression);
                    if (lambdaTarget != null) {
                        addEdge(owner, nodeId("Method", lambdaTarget), "ASYNC_DISPATCH", methodName, line, 0.65);
                    } else {
                        String unknownNode = nodeId("UnknownValue", methodId(method) + ":async-target:" + line);
                        addNode(unknownNode, "UnknownValue", "unknown-async-target");
                        addEdge(owner, unknownNode, "UNKNOWN_ASYNC_TARGET", methodName, line, 0.45);
                    }
                }
                if (isMqCall(methodName, lower)) {
                    String mq = firstStringLiteral(text);
                    String mqNode = nodeId("MQTopic", mq == null ? methodId(method) + ":" + line : mq);
                    addNode(mqNode, "MQTopic", mq == null ? "unknown-mq-topic" : mq);
                    addEdge(owner, mqNode, "PUBLISHES_MQ", methodName, line, 0.6);
                    addSemanticTag(owner, "mq-publish", line);
                }
            }
        });
    }

    private List<String> semanticTags(PsiMethod method, List<KnowledgeGraphSemantics.TableAccess> tableAccesses) {
        List<String> tags = new ArrayList<>();
        for (PsiAnnotation annotation : method.getAnnotations()) {
            String name = shortName(annotation);
            if ("Transactional".equals(name)) tags.add("transactional");
            if ("Async".equals(name)) tags.add("async");
            if ("Scheduled".equals(name)) tags.add("scheduled");
            if (isListenerAnnotation(name)) tags.add("mq-consume");
        }
        for (KnowledgeGraphSemantics.TableAccess access : tableAccesses) {
            if ("READS_TABLE".equals(access.edgeType())) tags.add("read-operation");
            if ("WRITES_TABLE".equals(access.edgeType())) tags.add("write-operation");
        }
        String lower = safeText(method.getText()).toLowerCase();
        if (lower.contains("http") || lower.contains("dubbo") || lower.contains("feign")
                || lower.contains("rpc") || lower.contains("thrift")) {
            tags.add("external-call");
        }
        return tags;
    }

    private void collectValueAnnotations(PsiClass psiClass, VirtualFile file) {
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
                addConfig(matcher.group(1), matcher.group(2), relativePath(file), "java-value-annotation");
                for (String accessor : accessorMethods(ownerClass, field.getName())) {
                    if (methods.containsKey(accessor)) {
                        addEdge(nodeId("Method", accessor), nodeId("ConfigKey", matcher.group(1)), "READS_CONFIG", "accessor", lineOrNull(annotation, FileDocumentManager.getInstance().getDocument(file)), 0.9);
                    }
                }
            }
        }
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
                        String text = readFile(path);
                        if (text == null) {
                            return;
                        }
                        if (lower.endsWith(".properties") || lower.endsWith(".yml") || lower.endsWith(".yaml") || lower.endsWith(".xml")) {
                            scanConfig(relative, text);
                        }
                        if (lower.endsWith(".xml") || lower.endsWith(".sql") || lower.endsWith(".java")) {
                            scanTables(relative, text);
                        }
                        if (lower.endsWith("pom.xml")) {
                            scanPom(relative, text);
                        }
                    });
        } catch (Exception ignored) {
        }
    }

    private void scanConfig(String file, String text) {
        for (String line : text.split("\\R")) {
            Matcher matcher = CONFIG_LINE.matcher(line);
            if (!matcher.matches()) {
                continue;
            }
            String key = matcher.group(1);
            String value = matcher.group(2);
            if (key.length() > 120 || value.length() > 500 || !isSearchableConfigKey(key)) {
                continue;
            }
            addConfig(key, value, file, "config-file");
        }
    }

    private void scanTables(String file, String text) {
        Matcher matcher = SQL_TABLE.matcher(text);
        while (matcher.find()) {
            String table = matcher.group(1).replace("`", "").replace("\"", "");
            if (table.contains("$") || table.length() < 2 || table.length() > 120) {
                continue;
            }
            String tableNode = nodeId("Table", table);
            addNode(tableNode, "Table", table);
            addEdge(projectNode(), tableNode, "USES_TABLE", file, null, 0.6);
        }
    }

    private void scanPom(String file, String text) {
        Matcher matcher = POM_DEPENDENCY.matcher(text);
        while (matcher.find()) {
            String dep = stripXml(matcher.group(1)) + ":" + stripXml(matcher.group(2));
            String depNode = nodeId("Dependency", dep);
            addNode(depNode, "Dependency", dep);
            addEdge(projectNode(), depNode, "USES_DEPENDENCY", stripXml(matcher.group(3)), null, 1.0);
        }
    }

    private void addConfig(String key, String value, String file, String source) {
        String keyNode = nodeId("ConfigKey", key);
        addNode(keyNode, "ConfigKey", key);
        addEdge(projectNode(), keyNode, "DEFINES_CONFIG", source, null, 1.0);
        String valueNode = nodeId("ConfigValue", key + ":" + file + ":" + value);
        addNode(valueNode, "ConfigValue", key + "=" + (value == null ? "unknown" : value));
        addEdge(keyNode, valueNode, "HAS_CONFIG_VALUE", file, null, 1.0);
        configs.putIfAbsent(key, new ConfigInfo(key));
    }

    private void linkConfigsToMethods() {
        for (String key : configs.keySet()) {
            if (!isSearchableConfigKey(key)) {
                continue;
            }
            String lowerKey = key.toLowerCase();
            for (String methodId : methods.keySet()) {
                MethodInfo info = methods.get(methodId);
                if (info == null) {
                    continue;
                }
                // Direct text matching is intentionally conservative; accessor links are stronger.
                if (methodId.toLowerCase().contains(lowerKey)) {
                    addEdge(nodeId("Method", methodId), nodeId("ConfigKey", key), "READS_CONFIG", "method-id", null, 0.45);
                }
            }
        }
    }

    private void addAop(PsiMethod method, String type, String aspect, String evidence, VirtualFile file, Integer line, double confidence) {
        String adviceNode = nodeId("AopAdvice", aspect + ":" + methodId(method));
        addNode(adviceNode, "AopAdvice", aspect);
        addEdge(nodeId("Method", methodId(method)), adviceNode, "ENHANCED_BY_AOP", type + ":" + evidence, line, confidence);
    }

    private void addNode(String id, String type, String label) {
        addNode(id, type, label, null);
    }

    private void addNode(String id, String type, String label, Map<String, String> properties) {
        Node existing = nodes.get(id);
        if (existing == null) {
            nodes.put(id, new Node(id, type, label, properties == null ? null : new LinkedHashMap<>(properties)));
            return;
        }
        if (properties == null || properties.isEmpty()) {
            return;
        }
        Map<String, String> merged = new LinkedHashMap<>();
        if (existing.properties != null) {
            merged.putAll(existing.properties);
        }
        merged.putAll(properties);
        nodes.put(id, new Node(existing.id, existing.type, existing.label, merged));
    }

    private void addEdge(String from, String to, String type, String label, Integer line, double confidence) {
        addEdge(from, to, type, label, line, confidence, "EXTRACTED", label, "EXTRACTED");
    }

    private void addEdge(String from, String to, String type, String label, Integer line, double confidence,
                         String sourceType, String evidence, String inferenceType) {
        String id = from + "--" + type + "--" + to + "--" + safeText(label) + "--" + line;
        edges.putIfAbsent(id, new Edge(id, from, to, type, label, line, confidence, sourceType, evidence, inferenceType));
    }

    private void addAnnotationEdge(String ownerNode, PsiAnnotation annotation, Integer line) {
        String annotationText = abbreviate(safeText(annotation.getText()), 300);
        String annotationName = shortName(annotation);
        String annotationNode = nodeId("Annotation", annotationName + ":" + annotationText);
        addNode(annotationNode, "Annotation", annotationName);
        addEdge(ownerNode, annotationNode, "HAS_ANNOTATION", annotationText, line, 0.95);
    }

    private void addTypeEdge(String fromNode, PsiType type, String edgeType, Integer line) {
        if (type == null) {
            return;
        }
        String typeName = type.getCanonicalText();
        if (typeName == null || typeName.isBlank()) {
            return;
        }
        String typeNode = nodeId("Type", typeName);
        addNode(typeNode, "Type", typeName);
        addEdge(fromNode, typeNode, edgeType, typeName, line, 0.9);
    }

    private void addSemanticTag(String ownerNode, String tag, Integer line) {
        if (tag == null || tag.isBlank()) {
            return;
        }
        String tagNode = nodeId("SemanticTag", tag);
        addNode(tagNode, "SemanticTag", tag);
        addEdge(ownerNode, tagNode, "HAS_SEMANTIC_TAG", tag, line, 0.72, "RULE_INFERRED", tag, "RULE_INFERRED");
    }

    private Map<String, String> methodProperties(PsiClass psiClass, PsiMethod method, String endpoint,
                                                 List<String> readTables, List<String> writeTables,
                                                 List<String> semanticTags) {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("name", method.getName());
        properties.put("className", classId(psiClass));
        properties.put("javadoc", javadoc(method));
        String returnType = method.getReturnType() == null ? null : method.getReturnType().getCanonicalText();
        KnowledgeGraphSemantics.SemanticInput input = new KnowledgeGraphSemantics.SemanticInput(
                endpoint == null ? "method" : "endpoint",
                methodId(method),
                classId(psiClass),
                method.getName(),
                endpoint,
                javadoc(method),
                parameterTypes(method),
                returnType,
                calledMethodLabels(method),
                readTables,
                writeTables,
                configKeys(method.getText()),
                semanticTags
        );
        properties.put("semanticDocument", KnowledgeGraphSemantics.semanticDocument(input));
        return properties;
    }

    private String writeJson() {
        JsonWriter json = new JsonWriter();
        json.beginObject();
        json.name("schemaVersion").value("0.2.0");
        json.name("meta").beginObject();
        json.name("projectName").value(project.getName());
        json.name("projectBasePath").value(project.getBasePath());
        json.name("generatedAt").value(Instant.now().toString());
        json.endObject();
        writeSummary(json);
        json.name("nodes").beginArray();
        for (Node node : nodes.values()) {
            json.beginObject();
            json.name("id").value(node.id);
            json.name("type").value(node.type);
            json.name("label").value(node.label);
            if (node.properties != null && !node.properties.isEmpty()) {
                json.name("properties").beginObject();
                for (Map.Entry<String, String> entry : node.properties.entrySet()) {
                    json.name(entry.getKey()).value(entry.getValue());
                }
                json.endObject();
            }
            json.endObject();
        }
        json.endArray();
        json.name("edges").beginArray();
        for (Edge edge : edges.values()) {
            json.beginObject();
            json.name("id").value(edge.id);
            json.name("from").value(edge.from);
            json.name("to").value(edge.to);
            json.name("type").value(edge.type);
            json.name("label").value(edge.label);
            json.name("line").value(edge.line);
            json.name("confidence").value(edge.confidence);
            json.name("sourceType").value(edge.sourceType);
            json.name("evidence").value(edge.evidence);
            json.name("inferenceType").value(edge.inferenceType);
            json.endObject();
        }
        json.endArray();
        json.endObject();
        return json.toString();
    }

    private void writeSummary(JsonWriter json) {
        Map<String, Integer> nodeTypes = new LinkedHashMap<>();
        Map<String, Integer> edgeTypes = new LinkedHashMap<>();
        for (Node node : nodes.values()) {
            nodeTypes.put(node.type, nodeTypes.getOrDefault(node.type, 0) + 1);
        }
        for (Edge edge : edges.values()) {
            edgeTypes.put(edge.type, edgeTypes.getOrDefault(edge.type, 0) + 1);
        }
        json.name("summary").beginObject();
        json.name("nodes").value(nodes.size());
        json.name("edges").value(edges.size());
        json.name("nodesByType").beginObject();
        for (Map.Entry<String, Integer> entry : nodeTypes.entrySet()) {
            json.name(entry.getKey()).value(entry.getValue());
        }
        json.endObject();
        json.name("edgesByType").beginObject();
        for (Map.Entry<String, Integer> entry : edgeTypes.entrySet()) {
            json.name(entry.getKey()).value(entry.getValue());
        }
        json.endObject();
        json.endObject();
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

    private List<String> parameterTypes(PsiMethod method) {
        List<String> values = new ArrayList<>();
        for (PsiParameter parameter : method.getParameterList().getParameters()) {
            values.add(parameter.getType().getCanonicalText());
        }
        return values;
    }

    private List<String> calledMethodLabels(PsiMethod method) {
        List<String> calls = new ArrayList<>();
        method.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@org.jetbrains.annotations.NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                PsiMethod resolved = expression.resolveMethod();
                String label = resolved == null ? expression.getMethodExpression().getText() : methodId(resolved);
                if (label != null && calls.size() < 40) {
                    calls.add(label);
                }
            }
        });
        return dedupe(calls);
    }

    private List<String> configKeys(String text) {
        List<String> keys = new ArrayList<>();
        Matcher matcher = SPRING_VALUE.matcher(safeText(text));
        while (matcher.find()) {
            keys.add(matcher.group(1));
        }
        return dedupe(keys);
    }

    private String classNodeType(PsiClass psiClass) {
        if (psiClass != null && psiClass.isInterface()) {
            return "Interface";
        }
        return "Class";
    }

    private List<String> accessorMethods(String ownerClass, String fieldName) {
        if (ownerClass == null || fieldName == null || fieldName.isBlank()) {
            return List.of();
        }
        String suffix = Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
        return List.of(ownerClass + "#get" + suffix + "()", ownerClass + "#is" + suffix + "()", ownerClass + "#set" + suffix + "(*)");
    }

    private boolean isExternalCodeCall(String targetMethod, String qualifier, String methodName) {
        if (targetMethod.startsWith("java.") || targetMethod.startsWith("javax.") || targetMethod.startsWith("jakarta.")
                || targetMethod.startsWith("org.slf4j.") || targetMethod.startsWith("org.apache.commons.")
                || targetMethod.startsWith("com.alibaba.fastjson.") || targetMethod.startsWith("lombok.")) {
            return false;
        }
        String text = (targetMethod + " " + safeText(qualifier) + " " + safeText(methodName)).toLowerCase();
        return text.contains("service") || text.contains("client") || text.contains("iface") || text.contains("api")
                || text.contains("rpc") || text.contains("idl") || text.contains("thrift") || text.contains("dubbo");
    }

    private String inferAsyncDispatchTarget(String methodName, String qualifier) {
        if (!"offer".equals(methodName) || qualifier == null || qualifier.isBlank()) {
            return null;
        }
        if (!qualifier.toLowerCase().matches(".*(handler|queue|executor).*")) {
            return null;
        }
        String simpleClass = Character.toUpperCase(qualifier.charAt(0)) + qualifier.substring(1);
        String candidate = null;
        for (String methodId : methods.keySet()) {
            String className = methodId.split("#")[0];
            int dot = className.lastIndexOf('.');
            String simpleName = dot >= 0 ? className.substring(dot + 1) : className;
            if (simpleClass.equals(simpleName) && methodId.contains("#execute(")) {
                if (candidate != null) {
                    return null;
                }
                candidate = methodId;
            }
        }
        return candidate;
    }

    private String externalEdgeType(String targetMethod) {
        String lower = targetMethod.toLowerCase();
        if (lower.contains("idl") || lower.contains("iface") || lower.contains("thrift")) {
            return "CALLS_EXTERNAL_IDL";
        }
        if (lower.contains("dubbo") || lower.contains("rpc")) {
            return "CALLS_EXTERNAL_RPC";
        }
        return "CALLS_EXTERNAL";
    }

    private boolean isRedisCall(String methodName, String lowerText) {
        return lowerText.contains("redis") || lowerText.contains("jedis")
                || lowerText.contains("hgetall") || lowerText.contains("setex") || lowerText.contains("pexpire")
                || ((lowerText.contains("cache")) && ("get".equals(methodName) || "set".equals(methodName) || "put".equals(methodName)));
    }

    private boolean isAsyncCall(String methodName, String lowerText) {
        return "submit".equals(methodName) || "execute".equals(methodName) || "runAsync".equals(methodName)
                || "supplyAsync".equals(methodName) || "sendAsync".equals(methodName) || methodName.startsWith("schedule")
                || ("start".equals(methodName) && lowerText.contains("thread"));
    }

    private boolean isMqCall(String methodName, String lowerText) {
        return ("send".equals(methodName) || "syncSend".equals(methodName) || "asyncSend".equals(methodName)
                || "convertAndSend".equals(methodName))
                && (lowerText.contains("kafka") || lowerText.contains("rabbit") || lowerText.contains("rocket")
                || lowerText.contains("mq") || lowerText.contains("topic"));
    }

    private boolean isListenerAnnotation(String name) {
        return name.endsWith("Listener") || name.contains("Kafka") || name.contains("Rabbit")
                || name.contains("RocketMQ") || name.contains("StreamListener") || name.contains("JmsListener");
    }

    private String firstProjectCallTarget(PsiMethodCallExpression expression) {
        final String[] target = new String[1];
        expression.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@org.jetbrains.annotations.NotNull PsiMethodCallExpression nested) {
                super.visitMethodCallExpression(nested);
                if (nested == expression || target[0] != null) {
                    return;
                }
                PsiMethod resolved = nested.resolveMethod();
                if (resolved == null) {
                    return;
                }
                String methodId = methodId(resolved);
                if (methods.containsKey(methodId)) {
                    target[0] = methodId;
                }
            }
        });
        return target[0];
    }

    private boolean isSearchableConfigKey(String key) {
        String value = safeText(key).trim();
        if (value.length() < 4 || value.length() > 120) {
            return false;
        }
        String lower = value.toLowerCase();
        if (Set.of("id", "class", "name", "value", "type", "ref", "key", "http", "version", "p").contains(lower)) {
            return false;
        }
        return value.contains(".") || value.contains("-") || value.contains("_") || value.contains("[");
    }

    private String firstStringLiteral(String text) {
        Matcher matcher = STRING_LITERAL.matcher(safeText(text));
        return matcher.find() ? matcher.group(1) : null;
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

    /** 提取方法的 javadoc 文本，清理格式 */
    private String javadoc(PsiMethod method) {
        var comment = method.getDocComment();
        if (comment == null) return "";
        return cleanDoc(comment.getText());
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

    private String abbreviate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "...";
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

    private String nodeId(String type, String value) {
        return type + ":" + safeText(value).replaceAll("\\s+", " ").trim();
    }

    private String projectNode() {
        return nodeId("Project", project.getName());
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

    private boolean isIgnored(Path path) {
        String value = path.toString().replace('\\', '/');
        return value.contains("/target/") || value.contains("/build/") || value.contains("/.git/")
                || value.contains("/.idea/") || value.endsWith("/code_index.json") || value.endsWith("/system_index.json")
                || value.endsWith("/knowledge_graph.json");
    }

    private String readFile(Path path) {
        try {
            long size = Files.size(path);
            if (size > 2_000_000) {
                return null;
            }
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String stripXml(String value) {
        if (value == null) {
            return null;
        }
        return value.replaceAll("<[^>]+>", "").trim();
    }

    private String safeText(String value) {
        return value == null ? "" : value;
    }

    private <T> List<T> dedupe(List<T> values) {
        return new ArrayList<>(new LinkedHashSet<>(values));
    }

    private record Node(String id, String type, String label, Map<String, String> properties) {
    }

    private record Edge(String id, String from, String to, String type, String label, Integer line, double confidence,
                        String sourceType, String evidence, String inferenceType) {
    }

    private record MethodInfo(String id, String classId, String file) {
    }

    private record ConfigInfo(String key) {
    }
}
