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
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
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

final class SystemIndexExporter {
    private static final Set<String> ENDPOINT_ANNOTATIONS = Set.of(
            "RequestMapping", "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping"
    );
    private static final Pattern STRING_LITERAL = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern CONFIG_LINE = Pattern.compile("^\\s*([A-Za-z0-9_.\\-\\[\\]]+)\\s*[:=]\\s*(.+?)\\s*$");
    private static final Pattern HTTP_URL = Pattern.compile("https?://[^\\s\"'<>]+");
    private static final Pattern JDBC_URL = Pattern.compile("jdbc:[^\\s\"'<>]+");
    private static final Pattern SQL_TABLE = Pattern.compile("(?i)\\b(?:from|join|into|update)\\s+([`\"A-Za-z0-9_.]+)");
    private static final Pattern POM_DEPENDENCY = Pattern.compile(
            "<dependency>[\\s\\S]*?<groupId>(.*?)</groupId>[\\s\\S]*?<artifactId>(.*?)</artifactId>[\\s\\S]*?(?:<version>(.*?)</version>)?[\\s\\S]*?</dependency>"
    );
    private static final Set<String> HTTP_TERMINAL_METHODS = Set.of(
            "newCall", "execute", "exchange", "send", "sendAsync", "getForObject", "getForEntity",
            "postForObject", "postForEntity", "postForLocation", "put", "delete", "patchForObject",
            "retrieve", "exchangeToMono", "exchangeToFlux", "bodyToMono", "bodyToFlux"
    );
    private static final Set<String> HTTP_NOISE_METHODS = Set.of(
            "build", "builder", "newBuilder", "connectTimeout", "readTimeout", "writeTimeout",
            "callTimeout", "retryOnConnectionFailure", "addInterceptor", "addNetworkInterceptor",
            "url", "method", "header", "headers", "addHeader", "removeHeader"
    );

    private final Project project;
    private final ProjectFileIndex fileIndex;
    private final PsiManager psiManager;
    private final Map<String, Endpoint> endpoints = new LinkedHashMap<>();
    private final Map<String, ExternalApi> externalApis = new LinkedHashMap<>();
    private final Map<String, ConfigFile> configFiles = new LinkedHashMap<>();
    private final Map<String, ConfigKey> configKeys = new LinkedHashMap<>();
    private final Map<String, Database> databases = new LinkedHashMap<>();
    private final Map<String, Table> tables = new LinkedHashMap<>();
    private final Map<String, MapperStatement> mapperStatements = new LinkedHashMap<>();
    private final Map<String, Dependency> dependencies = new LinkedHashMap<>();
    private final Map<String, MethodFact> methodFacts = new LinkedHashMap<>();
    private String projectVersion;

    SystemIndexExporter(Project project) {
        this.project = project;
        this.fileIndex = ProjectRootManager.getInstance(project).getFileIndex();
        this.psiManager = PsiManager.getInstance(project);
    }

    String export(ProgressIndicator indicator) {
        indicator.setText("Collecting system index");
        scanJava(indicator);
        scanProjectFiles(indicator);
        return writeJson();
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
                scanClass(psiClass, file, document, basePaths(psiClass));
            }
        }
    }

    private void scanClass(PsiClass psiClass, VirtualFile file, Document document, List<String> classPaths) {
        collectTableAnnotations(psiClass, file);
        collectValueAnnotations(psiClass, file);
        for (PsiMethod method : psiClass.getMethods()) {
            collectEndpoints(psiClass, method, file, document, classPaths);
            collectHttpClientUsage(method, file, document);
            collectMethodFacts(method, file, document);
        }
        for (PsiClass innerClass : psiClass.getInnerClasses()) {
            scanClass(innerClass, file, document, classPaths);
        }
    }

    private void collectEndpoints(PsiClass psiClass, PsiMethod method, VirtualFile file, Document document, List<String> classPaths) {
        for (PsiAnnotation annotation : method.getAnnotations()) {
            String shortName = shortName(annotation);
            if (!ENDPOINT_ANNOTATIONS.contains(shortName)) {
                continue;
            }
            List<String> methodPaths = annotationPaths(annotation);
            if (methodPaths.isEmpty()) {
                methodPaths = List.of("");
            }
            String httpMethod = httpMethod(shortName, safeText(annotation.getText()));
            for (String classPath : classPaths) {
                for (String methodPath : methodPaths) {
                    String path = normalizePath(classPath, methodPath);
                    String handler = methodId(method);
                    String key = httpMethod + " " + path + " " + handler;
                    endpoints.putIfAbsent(key, new Endpoint(key, httpMethod, path, handler, classId(psiClass), relativePath(file), lineOrNull(method, document)));
                }
            }
        }
    }

    private void collectHttpClientUsage(PsiMethod method, VirtualFile file, Document document) {
        String methodText = safeText(method.getText());
        Matcher methodUrlMatcher = HTTP_URL.matcher(methodText);
        boolean foundUrl = false;
        while (methodUrlMatcher.find()) {
            foundUrl = true;
            addExternalApi(
                    methodUrlMatcher.group(),
                    "literal-url",
                    method,
                    file,
                    lineOrNull(method, document),
                    null,
                    0.98,
                    null
            );
        }
        if (foundUrl) {
            return;
        }

        Set<String> terminalCalls = new LinkedHashSet<>();
        boolean[] sawHttpHint = new boolean[]{containsHttpHint(methodText)};
        method.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@org.jetbrains.annotations.NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                String text = safeText(expression.getText());
                String lower = text.toLowerCase();
                if (containsHttpHint(text)) {
                    sawHttpHint[0] = true;
                }
                String methodName = expression.getMethodExpression().getReferenceName();
                if (methodName == null || HTTP_NOISE_METHODS.contains(methodName)) {
                    return;
                }
                PsiMethod resolved = expression.resolveMethod();
                if (!isExternalHttpTerminalCall(methodName, resolved, lower)) {
                    return;
                }
                String callMethod = resolved == null ? methodName : methodId(resolved);
                if (!terminalCalls.add(callMethod + "@" + lineOrNull(expression, document))) {
                    return;
                }
                addExternalApi(
                        callMethod,
                        "http-client-method",
                        method,
                        file,
                        lineOrNull(expression, document),
                        callMethod,
                        0.58,
                        "url-unresolved"
                );
            }
        });

        // Do not record broad wrapper/init methods as external APIs. If no URL or terminal
        // HTTP client call is found, the external target is unknown for this method.
    }

    private void addExternalApi(String target, String source, PsiMethod method, VirtualFile file, Integer line,
                                String callMethod, double confidence, String fallbackReason) {
        String caller = methodId(method);
        String key = caller + " -> " + target + " @ " + line;
        externalApis.putIfAbsent(key, new ExternalApi(key, target, source, caller, relativePath(file), line, callMethod, confidence, fallbackReason));
    }

    private void collectMethodFacts(PsiMethod method, VirtualFile file, Document document) {
        String ownerMethod = methodId(method);
        for (PsiAnnotation annotation : method.getAnnotations()) {
            String name = shortName(annotation);
            String text = safeText(annotation.getText());
            Integer line = lineOrNull(annotation, document);
            if ("Transactional".equals(name)) {
                addMethodFact("transaction", "transaction", name, null, "annotation", text, ownerMethod, file, line, 0.9, null);
            } else if ("Scheduled".equals(name)) {
                addMethodFact("scheduled-job", "scheduled", name, null, "annotation", text, ownerMethod, file, line, 0.9, null);
            } else if ("Async".equals(name)) {
                addMethodFact("async", "async", name, firstAnnotationLiteral(text), "annotation", text, ownerMethod, file, line, 0.85, null);
            } else if (name.endsWith("Listener") || name.contains("Kafka") || name.contains("Rabbit") || name.contains("RocketMQ") || name.contains("StreamListener")) {
                addMethodFact("mq", "consume", firstAnnotationLiteral(text), firstAnnotationLiteral(text), "annotation", text, ownerMethod, file, line, 0.75, null);
            } else if (name.startsWith("Cache")) {
                addMethodFact("cache", name, firstAnnotationLiteral(text), firstAnnotationLiteral(text), "annotation", text, ownerMethod, file, line, 0.75, null);
            } else if (name.contains("PreAuthorize") || name.contains("Requires") || name.contains("Permission")) {
                addMethodFact("auth", name, firstAnnotationLiteral(text), firstAnnotationLiteral(text), "annotation", text, ownerMethod, file, line, 0.7, null);
            }
        }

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
                if (isMqProducer(methodName, lower)) {
                    addMethodFact("mq", "publish", firstStringLiteral(text), firstStringLiteral(text), "method-call", text, ownerMethod, file, line, 0.65, unknownIfNull(firstStringLiteral(text), "topic/tag comes from runtime expression"));
                }
                if (isAsyncCall(methodName, lower)) {
                    addMethodFact("async", "submit", expression.getMethodExpression().getText(), null, "method-call", text, ownerMethod, file, line, 0.65, "thread pool target/config may require bean resolution");
                }
                if (isCacheCall(methodName, lower)) {
                    addMethodFact("cache", methodName, firstStringLiteral(text), firstStringLiteral(text), "method-call", text, ownerMethod, file, line, 0.6, unknownIfNull(firstStringLiteral(text), "cache key comes from runtime expression"));
                }
                if (isRpcCall(lower)) {
                    addMethodFact("rpc", "rpc-or-sdk-call", methodName, null, "method-call", text, ownerMethod, file, line, 0.45, "RPC/SDK target requires framework-specific resolver");
                }
                if (isFallbackCall(lower)) {
                    addMethodFact("fallback", "fallback-or-degrade", methodName, null, "method-call", text, ownerMethod, file, line, 0.45, "fallback/degrade branch detected by naming or library hint");
                }
                if (isControlSwitch(lower)) {
                    addMethodFact("control-switch", "switch-or-gray-rule", methodName, firstStringLiteral(text), "method-call", text, ownerMethod, file, line, 0.45, unknownIfNull(firstStringLiteral(text), "switch key may be hidden behind method call"));
                }
            }
        });
    }

    private void addMethodFact(String type, String subtype, String name, String value, String source, String evidence,
                               String ownerMethod, VirtualFile file, Integer line, double confidence, String reason) {
        String id = ownerMethod + ":" + type + ":" + subtype + ":" + name + ":" + line;
        methodFacts.putIfAbsent(id, new MethodFact(id, type, subtype, name, value, value != null, source, abbreviate(evidence, 500),
                ownerMethod, relativePath(file), line, confidence, reason));
    }

    private void collectTableAnnotations(PsiClass psiClass, VirtualFile file) {
        for (PsiAnnotation annotation : psiClass.getAnnotations()) {
            String name = shortName(annotation);
            if (!"Table".equals(name) && !"TableName".equals(name)) {
                continue;
            }
            for (String tableName : annotationPaths(annotation)) {
                addTable(tableName, relativePath(file), "java-annotation");
            }
        }
    }

    private void collectValueAnnotations(PsiClass psiClass, VirtualFile file) {
        String ownerClass = classId(psiClass);
        for (PsiField field : psiClass.getFields()) {
            for (PsiAnnotation annotation : field.getAnnotations()) {
                if (!"Value".equals(shortName(annotation))) {
                    continue;
                }
                ConfigValue configValue = parseSpringValue(annotation.getText());
                if (configValue == null) {
                    continue;
                }
                configKeys.putIfAbsent(
                        relativePath(file) + ":" + configValue.key + ":" + field.getName(),
                        new ConfigKey(
                                configValue.key,
                                configValue.defaultValue,
                                relativePath(file),
                                "java-value-annotation",
                                ownerClass,
                                field.getName(),
                                accessorMethods(ownerClass, field.getName())
                        )
                );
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
                            scanConfigFile(relative, text);
                        }
                        if (lower.endsWith(".xml")) {
                            scanMapperXml(relative, text);
                        }
                        if (lower.endsWith(".sql") || lower.endsWith(".xml") || lower.endsWith(".java")) {
                            scanTables(relative, text, "sql-text");
                        }
                        if (lower.endsWith("pom.xml")) {
                            scanPom(relative, text);
                        }
                    });
        } catch (Exception ignored) {
        }
    }

    private void scanConfigFile(String relativePath, String text) {
        ConfigFile configFile = new ConfigFile(relativePath);
        Matcher http = HTTP_URL.matcher(text);
        while (http.find()) {
            configFile.urls.add(http.group());
            externalApis.putIfAbsent("config:" + relativePath + ":" + http.group(),
                    new ExternalApi("config:" + relativePath + ":" + http.group(), http.group(), "config-url", null, relativePath, null, null, 0.9, null));
        }
        Matcher jdbc = JDBC_URL.matcher(text);
        while (jdbc.find()) {
            String url = jdbc.group();
            configFile.jdbcUrls.add(url);
            databases.putIfAbsent(url, new Database(url, url, relativePath));
        }
        for (String line : text.split("\\R")) {
            Matcher matcher = CONFIG_LINE.matcher(line);
            if (!matcher.matches()) {
                continue;
            }
            String key = matcher.group(1);
            String value = matcher.group(2);
            if (key.length() > 120 || value.length() > 500) {
                continue;
            }
            configFile.keys.add(key);
            configKeys.putIfAbsent(relativePath + ":" + key, new ConfigKey(key, value, relativePath, "config-file", null, null, List.of()));
        }
        if (!configFile.keys.isEmpty() || !configFile.urls.isEmpty() || !configFile.jdbcUrls.isEmpty()) {
            configFiles.putIfAbsent(relativePath, configFile);
        }
    }

    private void scanMapperXml(String relativePath, String text) {
        if (!text.contains("<mapper") && !text.contains("<select") && !text.contains("<insert")
                && !text.contains("<update") && !text.contains("<delete")) {
            return;
        }
        String namespace = xmlAttribute(text, "namespace");
        Pattern statement = Pattern.compile("<(select|insert|update|delete)\\b([^>]*)>([\\s\\S]*?)</\\1>", Pattern.CASE_INSENSITIVE);
        Matcher matcher = statement.matcher(text);
        while (matcher.find()) {
            String type = matcher.group(1).toLowerCase();
            String attrs = matcher.group(2);
            String id = xmlAttribute(attrs, "id");
            String sql = matcher.group(3).replaceAll("\\s+", " ").trim();
            String key = relativePath + ":" + type + ":" + id;
            MapperStatement mapper = new MapperStatement(key, namespace, id, type, relativePath, abbreviate(sql, 600));
            mapperStatements.putIfAbsent(key, mapper);
            collectTables(sql, relativePath, "mybatis-" + type, mapper.tables);
        }
    }

    private void scanTables(String relativePath, String text, String source) {
        collectTables(text, relativePath, source, null);
    }

    private void collectTables(String text, String relativePath, String source, Set<String> targetSet) {
        Matcher matcher = SQL_TABLE.matcher(text);
        while (matcher.find()) {
            String raw = matcher.group(1).replace("`", "").replace("\"", "");
            if (raw.contains("$") || raw.length() < 2 || raw.length() > 120) {
                continue;
            }
            addTable(raw, relativePath, source);
            if (targetSet != null) {
                targetSet.add(raw);
            }
        }
    }

    private void scanPom(String relativePath, String text) {
        if (projectVersion == null) {
            Matcher projectVersionMatcher = Pattern.compile("<project[\\s\\S]*?<version>(.*?)</version>", Pattern.CASE_INSENSITIVE).matcher(text);
            if (projectVersionMatcher.find()) {
                projectVersion = stripXml(projectVersionMatcher.group(1));
            }
        }
        Matcher matcher = POM_DEPENDENCY.matcher(text);
        while (matcher.find()) {
            String group = stripXml(matcher.group(1));
            String artifact = stripXml(matcher.group(2));
            String version = stripXml(matcher.group(3));
            String key = group + ":" + artifact;
            dependencies.putIfAbsent(key, new Dependency(group, artifact, version, relativePath));
        }
    }

    private String writeJson() {
        JsonWriter json = new JsonWriter();
        json.beginObject();
        json.name("schemaVersion").value("0.1.0");
        json.name("projectName").value(project.getName());
        json.name("projectBasePath").value(project.getBasePath());
        writeMetadata(json);
        json.name("summary").beginObject();
        json.name("endpoints").value(endpoints.size());
        json.name("externalApis").value(externalApis.size());
        json.name("configFiles").value(configFiles.size());
        json.name("configKeys").value(configKeys.size());
        json.name("databases").value(databases.size());
        json.name("tables").value(tables.size());
        json.name("mapperStatements").value(mapperStatements.size());
        json.name("dependencies").value(dependencies.size());
        json.name("methodFacts").value(methodFacts.size());
        json.endObject();
        writeEndpoints(json);
        writeExternalApis(json);
        writeConfigFiles(json);
        writeConfigKeys(json);
        writeDatabases(json);
        writeTables(json);
        writeMapperStatements(json);
        writeDependencies(json);
        writeMethodFacts(json);
        writeGraph(json);
        json.endObject();
        return json.toString();
    }

    private void writeMetadata(JsonWriter json) {
        json.name("source").beginObject();
        json.name("projectVersion").value(projectVersion);
        json.name("gitBranch").value(git("rev-parse", "--abbrev-ref", "HEAD"));
        json.name("gitCommit").value(git("rev-parse", "HEAD"));
        json.name("gitShortCommit").value(git("rev-parse", "--short", "HEAD"));
        json.name("gitDirty").value(isGitDirty());
        json.endObject();
        json.name("export").beginObject();
        json.name("exportedAt").value(Instant.now().toString());
        json.name("pluginVersion").value("0.1.0");
        json.name("schemaVersion").value("0.1.0");
        json.endObject();
    }

    private void writeEndpoints(JsonWriter json) {
        json.name("endpoints").beginArray();
        for (Endpoint endpoint : endpoints.values()) {
            json.beginObject();
            json.name("id").value(endpoint.id);
            json.name("method").value(endpoint.method);
            json.name("path").value(endpoint.path);
            json.name("handler").value(endpoint.handler);
            json.name("className").value(endpoint.className);
            json.name("file").value(endpoint.file);
            json.name("line").value(endpoint.line);
            json.endObject();
        }
        json.endArray();
    }

    private void writeExternalApis(JsonWriter json) {
        json.name("externalApis").beginArray();
        for (ExternalApi api : externalApis.values()) {
            json.beginObject();
            json.name("id").value(api.id);
            json.name("target").value(api.target);
            json.name("source").value(api.source);
            json.name("caller").value(api.caller);
            json.name("file").value(api.file);
            json.name("line").value(api.line);
            json.name("callMethod").value(api.callMethod);
            json.name("confidence").value(api.confidence);
            json.name("fallbackReason").value(api.fallbackReason);
            json.endObject();
        }
        json.endArray();
    }

    private void writeConfigFiles(JsonWriter json) {
        json.name("configFiles").beginArray();
        for (ConfigFile file : configFiles.values()) {
            json.beginObject();
            json.name("path").value(file.path);
            json.name("keys").beginArray();
            for (String key : file.keys) json.value(key);
            json.endArray();
            json.name("urls").beginArray();
            for (String url : file.urls) json.value(url);
            json.endArray();
            json.name("jdbcUrls").beginArray();
            for (String url : file.jdbcUrls) json.value(url);
            json.endArray();
            json.endObject();
        }
        json.endArray();
    }

    private void writeConfigKeys(JsonWriter json) {
        json.name("configKeys").beginArray();
        for (ConfigKey key : configKeys.values()) {
            json.beginObject();
            json.name("key").value(key.key);
            json.name("value").value(key.value);
            json.name("file").value(key.file);
            json.name("source").value(key.source);
            json.name("ownerClass").value(key.ownerClass);
            json.name("ownerField").value(key.ownerField);
            json.name("accessorMethods").beginArray();
            for (String method : key.accessorMethods) json.value(method);
            json.endArray();
            json.endObject();
        }
        json.endArray();
    }

    private void writeDatabases(JsonWriter json) {
        json.name("databases").beginArray();
        for (Database database : databases.values()) {
            json.beginObject();
            json.name("id").value(database.id);
            json.name("url").value(database.url);
            json.name("file").value(database.file);
            json.endObject();
        }
        json.endArray();
    }

    private void writeTables(JsonWriter json) {
        json.name("tables").beginArray();
        for (Table table : tables.values()) {
            json.beginObject();
            json.name("name").value(table.name);
            json.name("sources").beginArray();
            for (String source : table.sources) json.value(source);
            json.endArray();
            json.endObject();
        }
        json.endArray();
    }

    private void writeMapperStatements(JsonWriter json) {
        json.name("mapperStatements").beginArray();
        for (MapperStatement mapper : mapperStatements.values()) {
            json.beginObject();
            json.name("id").value(mapper.id);
            json.name("namespace").value(mapper.namespace);
            json.name("statementId").value(mapper.statementId);
            json.name("operation").value(mapper.operation);
            json.name("file").value(mapper.file);
            json.name("sql").value(mapper.sql);
            json.name("tables").beginArray();
            for (String table : mapper.tables) json.value(table);
            json.endArray();
            json.endObject();
        }
        json.endArray();
    }

    private void writeDependencies(JsonWriter json) {
        json.name("dependencies").beginArray();
        for (Dependency dependency : dependencies.values()) {
            json.beginObject();
            json.name("groupId").value(dependency.groupId);
            json.name("artifactId").value(dependency.artifactId);
            json.name("version").value(dependency.version);
            json.name("file").value(dependency.file);
            json.endObject();
        }
        json.endArray();
    }

    private void writeMethodFacts(JsonWriter json) {
        json.name("methodFacts").beginArray();
        for (MethodFact fact : methodFacts.values()) {
            json.beginObject();
            json.name("id").value(fact.id);
            json.name("type").value(fact.type);
            json.name("subtype").value(fact.subtype);
            json.name("name").value(fact.name);
            json.name("value").value(fact.value);
            json.name("valueKnown").value(fact.valueKnown);
            json.name("source").value(fact.source);
            json.name("evidence").value(fact.evidence);
            json.name("ownerMethod").value(fact.ownerMethod);
            json.name("file").value(fact.file);
            json.name("line").value(fact.line);
            json.name("confidence").value(fact.confidence);
            json.name("reason").value(fact.reason);
            json.endObject();
        }
        json.endArray();
    }

    private void writeGraph(JsonWriter json) {
        json.name("graph").beginObject();
        json.name("nodes").beginArray();
        node(json, "system:" + project.getName(), "System", project.getName());
        for (Endpoint endpoint : endpoints.values()) node(json, "endpoint:" + endpoint.id, "Endpoint", endpoint.method + " " + endpoint.path);
        for (ExternalApi api : externalApis.values()) node(json, "external:" + api.id, "ExternalApi", api.target);
        for (Table table : tables.values()) node(json, "table:" + table.name, "Table", table.name);
        for (ConfigKey key : configKeys.values()) node(json, "config:" + key.file + ":" + key.key, "ConfigKey", key.key);
        json.endArray();
        json.name("edges").beginArray();
        String system = "system:" + project.getName();
        for (Endpoint endpoint : endpoints.values()) edge(json, system, "endpoint:" + endpoint.id, "EXPOSES");
        for (ExternalApi api : externalApis.values()) edge(json, system, "external:" + api.id, "CALLS_EXTERNAL");
        for (Table table : tables.values()) edge(json, system, "table:" + table.name, "USES_TABLE");
        for (ConfigKey key : configKeys.values()) edge(json, system, "config:" + key.file + ":" + key.key, "DEFINES_CONFIG");
        json.endArray();
        json.endObject();
    }

    private void node(JsonWriter json, String id, String type, String label) {
        json.beginObject();
        json.name("id").value(id);
        json.name("type").value(type);
        json.name("label").value(label);
        json.endObject();
    }

    private void edge(JsonWriter json, String from, String to, String type) {
        json.beginObject();
        json.name("from").value(from);
        json.name("to").value(to);
        json.name("type").value(type);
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

    private String firstAnnotationLiteral(String text) {
        return firstStringLiteral(text);
    }

    private String firstStringLiteral(String text) {
        Matcher matcher = STRING_LITERAL.matcher(safeText(text));
        return matcher.find() ? matcher.group(1) : null;
    }

    private String unknownIfNull(String value, String reason) {
        return value == null ? reason : null;
    }

    private boolean isMqProducer(String methodName, String lowerText) {
        return ("send".equals(methodName) || "syncSend".equals(methodName) || "asyncSend".equals(methodName)
                || "convertAndSend".equals(methodName))
                && (lowerText.contains("kafka") || lowerText.contains("rabbit") || lowerText.contains("rocket")
                || lowerText.contains("streambridge") || lowerText.contains("mq") || lowerText.contains("topic"));
    }

    private boolean isAsyncCall(String methodName, String lowerText) {
        return "submit".equals(methodName) || "execute".equals(methodName) || "runAsync".equals(methodName)
                || "supplyAsync".equals(methodName) || ("start".equals(methodName) && lowerText.contains("thread"));
    }

    private boolean isCacheCall(String methodName, String lowerText) {
        return (lowerText.contains("redis") || lowerText.contains("cache"))
                && ("get".equals(methodName) || "set".equals(methodName) || "delete".equals(methodName)
                || "del".equals(methodName) || "expire".equals(methodName) || "put".equals(methodName)
                || "evict".equals(methodName));
    }

    private boolean isRpcCall(String lowerText) {
        return lowerText.contains("dubbo") || lowerText.contains("feign") || lowerText.contains("grpc")
                || lowerText.contains("thrift") || lowerText.contains("rpc");
    }

    private boolean isFallbackCall(String lowerText) {
        return lowerText.contains("fallback") || lowerText.contains("hystrix") || lowerText.contains("sentinel")
                || lowerText.contains("degrade") || lowerText.contains("retry");
    }

    private boolean isControlSwitch(String lowerText) {
        return lowerText.contains("switch") || lowerText.contains("enable") || lowerText.contains("enabled")
                || lowerText.contains("gray") || lowerText.contains("whitelist") || lowerText.contains("blacklist");
    }

    private ConfigValue parseSpringValue(String annotationText) {
        Matcher matcher = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?}").matcher(safeText(annotationText));
        if (!matcher.find()) {
            return null;
        }
        return new ConfigValue(matcher.group(1), matcher.group(2));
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
        String combined = (classPath == null ? "" : classPath) + "/" + (methodPath == null ? "" : methodPath);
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

    private void addTable(String name, String file, String source) {
        Table table = tables.computeIfAbsent(name, Table::new);
        table.sources.add(source + ":" + file);
    }

    private boolean containsHttpHint(String text) {
        String lower = text == null ? "" : text.toLowerCase();
        return lower.contains("http") || lower.contains("url") || lower.contains("okhttp")
                || lower.contains("resttemplate") || lower.contains("webclient") || lower.contains("httpclient");
    }

    private boolean isExternalHttpTerminalCall(String methodName, PsiMethod resolved, String expressionTextLower) {
        if (!HTTP_TERMINAL_METHODS.contains(methodName)) {
            return false;
        }
        if (resolved == null) {
            return containsHttpHint(expressionTextLower);
        }
        PsiClass containingClass = resolved.getContainingClass();
        String className = classId(containingClass);
        if (className == null) {
            return containsHttpHint(expressionTextLower);
        }
        String lowerClass = className.toLowerCase();
        return lowerClass.startsWith("okhttp3.")
                || lowerClass.startsWith("org.springframework.web.client.")
                || lowerClass.startsWith("org.springframework.web.reactive.function.client.")
                || lowerClass.startsWith("java.net.http.")
                || lowerClass.startsWith("org.apache.http.")
                || lowerClass.startsWith("org.apache.hc.")
                || lowerClass.contains(".http.");
    }

    private boolean isIgnored(Path path) {
        String value = path.toString().replace('\\', '/');
        return value.contains("/target/") || value.contains("/build/") || value.contains("/.git/")
                || value.contains("/.idea/") || value.endsWith("/code_index.json") || value.endsWith("/system_index.json");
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

    private String relativePath(VirtualFile file) {
        String basePath = project.getBasePath();
        if (basePath == null) {
            return file.getPath();
        }
        String path = file.getPath();
        String normalizedBase = basePath.replace('\\', '/');
        return path.startsWith(normalizedBase + "/") ? path.substring(normalizedBase.length() + 1) : path;
    }

    private String xmlAttribute(String text, String name) {
        Matcher matcher = Pattern.compile(name + "\\s*=\\s*\"([^\"]*)\"").matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private String stripXml(String value) {
        if (value == null) {
            return null;
        }
        return value.replaceAll("<[^>]+>", "").trim();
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

    private String git(String... args) {
        String basePath = project.getBasePath();
        if (basePath == null) {
            return null;
        }
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("-C");
        command.add(basePath);
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) || process.exitValue() != 0) {
                return null;
            }
            String value = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return value.isEmpty() ? null : value;
        } catch (Exception ignored) {
            return null;
        }
    }

    private boolean isGitDirty() {
        String status = git("status", "--porcelain");
        return status != null && !status.isBlank();
    }

    private record Endpoint(String id, String method, String path, String handler, String className, String file, Integer line) {
    }

    private record ExternalApi(String id, String target, String source, String caller, String file, Integer line,
                               String callMethod, double confidence, String fallbackReason) {
    }

    private record MethodFact(String id, String type, String subtype, String name, String value, boolean valueKnown,
                              String source, String evidence, String ownerMethod, String file, Integer line,
                              double confidence, String reason) {
    }

    private static final class ConfigFile {
        private final String path;
        private final Set<String> keys = new LinkedHashSet<>();
        private final Set<String> urls = new LinkedHashSet<>();
        private final Set<String> jdbcUrls = new LinkedHashSet<>();

        private ConfigFile(String path) {
            this.path = path;
        }
    }

    private record ConfigValue(String key, String defaultValue) {
    }

    private record ConfigKey(String key, String value, String file, String source, String ownerClass, String ownerField,
                             List<String> accessorMethods) {
    }

    private record Database(String id, String url, String file) {
    }

    private static final class Table {
        private final String name;
        private final Set<String> sources = new LinkedHashSet<>();

        private Table(String name) {
            this.name = name;
        }
    }

    private static final class MapperStatement {
        private final String id;
        private final String namespace;
        private final String statementId;
        private final String operation;
        private final String file;
        private final String sql;
        private final Set<String> tables = new LinkedHashSet<>();

        private MapperStatement(String id, String namespace, String statementId, String operation, String file, String sql) {
            this.id = id;
            this.namespace = namespace;
            this.statementId = statementId;
            this.operation = operation;
            this.file = file;
            this.sql = sql;
        }
    }

    private record Dependency(String groupId, String artifactId, String version, String file) {
    }
}
