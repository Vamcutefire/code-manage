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
import com.intellij.psi.search.FileTypeIndex;
import com.intellij.psi.search.GlobalSearchScope;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ExternalCallsExporter {
    private static final Pattern HTTP_URL = Pattern.compile("https?://[^\\s\"'<>]+");
    private static final Pattern CONFIG_LINE = Pattern.compile("^\\s*([A-Za-z0-9_.\\-\\[\\]]+)\\s*[:=]\\s*(.+?)\\s*$");
    private static final Pattern PATH_LITERAL = Pattern.compile("\"(/[A-Za-z0-9_./{}?=&:%\\-]+)\"");
    private static final Set<String> HTTP_TERMINAL_METHODS = Set.of(
            "newCall", "execute", "exchange", "send", "sendAsync", "getForObject", "getForEntity",
            "postForObject", "postForEntity", "postForLocation", "put", "delete", "patchForObject",
            "retrieve", "exchangeToMono", "exchangeToFlux", "bodyToMono", "bodyToFlux"
    );

    private final Project project;
    private final ProjectFileIndex fileIndex;
    private final PsiManager psiManager;
    private final List<ExternalCall> calls = new ArrayList<>();

    ExternalCallsExporter(Project project) {
        this.project = project;
        this.fileIndex = ProjectRootManager.getInstance(project).getFileIndex();
        this.psiManager = PsiManager.getInstance(project);
    }

    String export(ProgressIndicator indicator) {
        indicator.setText("Collecting external calls");
        scanProjectFiles(indicator);
        scanJava(indicator);
        return writeJson();
    }

    private void scanProjectFiles(ProgressIndicator indicator) {
        String basePath = project.getBasePath();
        if (basePath == null) return;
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
                        if (text == null) return;
                        for (String line : text.split("\\R")) {
                            Matcher matcher = CONFIG_LINE.matcher(line);
                            if (!matcher.matches()) continue;
                            String key = matcher.group(1);
                            String value = stripQuotes(matcher.group(2));
                            if (!looksLikeExternalConfig(key, value)) continue;
                            ExternalCall call = fromConfig(key, value, relative);
                            calls.add(call);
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
        for (PsiMethod method : psiClass.getMethods()) {
            scanMethod(method, file, document);
        }
        for (PsiClass inner : psiClass.getInnerClasses()) {
            scanClass(inner, file, document);
        }
    }

    private void scanMethod(PsiMethod method, VirtualFile file, Document document) {
        String methodText = safeText(method.getText());
        Matcher urlMatcher = HTTP_URL.matcher(methodText);
        while (urlMatcher.find()) {
            String url = urlMatcher.group();
            calls.add(fromUrl(methodId(method), url, relativePath(file), lineOrNull(method, document), "literal-url", 0.95));
        }

        method.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@org.jetbrains.annotations.NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                PsiReferenceExpression methodExpression = expression.getMethodExpression();
                String methodName = methodExpression.getReferenceName();
                if (methodName == null || !HTTP_TERMINAL_METHODS.contains(methodName)) {
                    return;
                }
                PsiMethod resolved = expression.resolveMethod();
                String expressionText = safeText(expression.getText());
                if (!containsHttpHint(expressionText) && !isExternalHttpClass(resolved)) {
                    return;
                }
                String pathLiteral = firstPathLiteral(expressionText);
                calls.add(new ExternalCall(
                        id(methodId(method), methodName, lineOrNull(expression, document)),
                        methodId(method),
                        "HTTP",
                        inferHttpMethod(methodName, expressionText),
                        null,
                        pathLiteral,
                        null,
                        null,
                        null,
                        pathLiteral == null ? null : inferTargetEndpoint(inferHttpMethod(methodName, expressionText), pathLiteral),
                        pathLiteral == null ? "unresolved" : "candidate",
                        pathLiteral == null ? 0.45 : 0.65,
                        relativePath(file),
                        lineOrNull(expression, document),
                        List.of("HTTP client terminal call: " + methodName)
                ));
            }
        });
    }

    private ExternalCall fromConfig(String key, String value, String file) {
        String url = value.startsWith("http://") || value.startsWith("https://") ? value : null;
        String path = url == null ? pathCandidate(value) : pathFromUrl(url);
        String service = serviceCandidate(key, url);
        return new ExternalCall(
                id("config", key, null),
                null,
                "HTTP",
                "UNKNOWN",
                url,
                path,
                key,
                service,
                service,
                path == null ? null : inferTargetEndpoint("UNKNOWN", path),
                path == null ? "unresolved" : "candidate",
                path == null ? 0.45 : 0.75,
                file,
                null,
                List.of("config key/value indicates external URL or path")
        );
    }

    private ExternalCall fromUrl(String callerMethod, String url, String file, Integer line, String evidence, double confidence) {
        String path = pathFromUrl(url);
        String service = serviceCandidate(null, url);
        return new ExternalCall(
                id(callerMethod, url, line),
                callerMethod,
                "HTTP",
                "UNKNOWN",
                url,
                path,
                null,
                service,
                service,
                path == null ? null : inferTargetEndpoint("UNKNOWN", path),
                path == null ? "unresolved" : "candidate",
                confidence,
                file,
                line,
                List.of(evidence)
        );
    }

    private String writeJson() {
        JsonWriter json = new JsonWriter();
        json.beginObject();
        json.name("schemaVersion").value("1.0");
        json.name("projectName").value(project.getName());
        json.name("projectBasePath").value(project.getBasePath());
        json.name("generatedAt").value(Instant.now().toString());
        json.name("summary").beginObject();
        json.name("externalCalls").value(calls.size());
        json.endObject();
        json.name("externalCalls").beginArray();
        int index = 1;
        for (ExternalCall call : calls) {
            writeCall(json, call.withStableId(index++));
        }
        json.endArray();
        json.endObject();
        return json.toString();
    }

    private void writeCall(JsonWriter json, ExternalCall call) {
        json.beginObject();
        json.name("id").value(call.id);
        json.name("callerMethod").value(call.callerMethod);
        json.name("callType").value(call.callType);
        json.name("httpMethod").value(call.httpMethod);
        json.name("urlLiteral").value(call.urlLiteral);
        json.name("pathLiteral").value(call.pathLiteral);
        json.name("urlConfigKey").value(call.urlConfigKey);
        json.name("serviceName").value(call.serviceName);
        json.name("targetSystemCandidate").value(call.targetSystemCandidate);
        json.name("targetEndpointCandidate").value(call.targetEndpointCandidate);
        json.name("resolutionStatus").value(call.resolutionStatus);
        json.name("confidence").value(call.confidence);
        json.name("sourceFile").value(call.sourceFile);
        json.name("line").value(call.line);
        json.name("evidence").beginArray();
        for (String evidence : call.evidence) json.value(evidence);
        json.endArray();
        json.endObject();
    }

    private boolean looksLikeExternalConfig(String key, String value) {
        String text = (safeText(key) + " " + safeText(value)).toLowerCase();
        return text.contains("http://") || text.contains("https://") || text.contains(".url")
                || text.contains("url.") || text.contains("endpoint") || text.contains("host")
                || text.contains("domain") || text.contains("service");
    }

    private String firstPathLiteral(String text) {
        Matcher matcher = PATH_LITERAL.matcher(safeText(text));
        return matcher.find() ? matcher.group(1) : null;
    }

    private String pathCandidate(String value) {
        String text = safeText(value).trim();
        return text.startsWith("/") ? text : null;
    }

    private String pathFromUrl(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getRawPath();
            return path == null || path.isBlank() ? "/" : path;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String serviceCandidate(String key, String url) {
        if (url != null) {
            try {
                String host = URI.create(url).getHost();
                if (host != null) {
                    String[] parts = host.split("\\.");
                    return parts.length == 0 ? host : parts[0];
                }
            } catch (Exception ignored) {
            }
        }
        String text = safeText(key).toLowerCase();
        for (String part : text.split("[._\\-]+")) {
            if (part.length() >= 3 && !Set.of("url", "http", "https", "host", "domain", "service").contains(part)) {
                return part;
            }
        }
        return null;
    }

    private String inferTargetEndpoint(String method, String path) {
        if (path == null) return null;
        return safeText(method == null || "UNKNOWN".equals(method) ? "ANY" : method) + " " + path;
    }

    private String inferHttpMethod(String methodName, String text) {
        String lower = (safeText(methodName) + " " + safeText(text)).toLowerCase();
        if (lower.contains("post")) return "POST";
        if (lower.contains("put")) return "PUT";
        if (lower.contains("delete")) return "DELETE";
        if (lower.contains("patch")) return "PATCH";
        if (lower.contains("get")) return "GET";
        return "UNKNOWN";
    }

    private boolean containsHttpHint(String text) {
        String lower = safeText(text).toLowerCase();
        return lower.contains("http") || lower.contains("url") || lower.contains("resttemplate")
                || lower.contains("webclient") || lower.contains("okhttp") || lower.contains("httpclient");
    }

    private boolean isExternalHttpClass(PsiMethod resolved) {
        if (resolved == null) return false;
        PsiClass containingClass = resolved.getContainingClass();
        String className = classId(containingClass);
        if (className == null) return false;
        String lower = className.toLowerCase();
        return lower.startsWith("okhttp3.")
                || lower.startsWith("org.springframework.web.client.")
                || lower.startsWith("org.springframework.web.reactive.function.client.")
                || lower.startsWith("java.net.http.")
                || lower.startsWith("org.apache.http.")
                || lower.startsWith("org.apache.hc.");
    }

    private String id(String first, String second, Integer line) {
        return safeText(first) + ":" + safeText(second) + ":" + line;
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

    private Integer lineOrNull(PsiElement element, Document document) {
        TextRange range = element.getTextRange();
        if (document == null || range == null) return null;
        return document.getLineNumber(range.getStartOffset()) + 1;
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

    private record ExternalCall(String id, String callerMethod, String callType, String httpMethod,
                                String urlLiteral, String pathLiteral, String urlConfigKey, String serviceName,
                                String targetSystemCandidate, String targetEndpointCandidate,
                                String resolutionStatus, double confidence, String sourceFile, Integer line,
                                List<String> evidence) {
        private ExternalCall withStableId(int index) {
            return new ExternalCall(String.format("external-call-%03d", index), callerMethod, callType, httpMethod,
                    urlLiteral, pathLiteral, urlConfigKey, serviceName, targetSystemCandidate,
                    targetEndpointCandidate, resolutionStatus, confidence, sourceFile, line, evidence);
        }
    }
}
