package com.codex.codeindex;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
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
import com.intellij.psi.search.FileTypeIndex;
import com.intellij.psi.search.GlobalSearchScope;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

final class JavaCodeIndexExporter {
    private final Project project;
    private final ProjectFileIndex fileIndex;
    private final PsiManager psiManager;

    JavaCodeIndexExporter(Project project) {
        this.project = project;
        this.fileIndex = ProjectRootManager.getInstance(project).getFileIndex();
        this.psiManager = PsiManager.getInstance(project);
    }

    String export(ProgressIndicator indicator) {
        List<VirtualFile> javaFiles = new ArrayList<>(FileTypeIndex.getFiles(
                JavaFileType.INSTANCE,
                GlobalSearchScope.projectScope(project)
        ));
        javaFiles.sort(Comparator.comparing(VirtualFile::getPath));

        JsonWriter json = new JsonWriter();
        json.beginObject();
        json.name("schemaVersion").value("0.1.0");
        json.name("projectName").value(project.getName());
        json.name("projectBasePath").value(project.getBasePath());
        json.name("gitCommit").value(gitCommit());
        json.name("files").beginArray();

        for (int i = 0; i < javaFiles.size(); i++) {
            indicator.checkCanceled();
            VirtualFile file = javaFiles.get(i);
            indicator.setFraction(javaFiles.isEmpty() ? 1.0 : (double) i / javaFiles.size());
            indicator.setText2(file.getPath());
            PsiFile psiFile = psiManager.findFile(file);
            if (psiFile instanceof PsiJavaFile javaFile && fileIndex.isInSourceContent(file)) {
                writeJavaFile(json, javaFile, file);
            }
        }

        json.endArray();
        json.endObject();
        return json.toString();
    }

    private void writeJavaFile(JsonWriter json, PsiJavaFile javaFile, VirtualFile file) {
        Document document = FileDocumentManager.getInstance().getDocument(file);
        json.beginObject();
        json.name("path").value(relativePath(file));
        json.name("absolutePath").value(file.getPath());
        Module module = ModuleUtilCore.findModuleForFile(file, project);
        json.name("module").value(module == null ? null : module.getName());
        json.name("packageName").value(javaFile.getPackageName());
        json.name("sourceRoot").value(sourceRoot(file));
        json.name("imports").beginArray();
        PsiImportList importList = javaFile.getImportList();
        if (importList != null) {
            for (PsiImportStatementBase importStatement : importList.getAllImportStatements()) {
                json.value(importStatement.getText());
            }
        }
        json.endArray();
        json.name("classes").beginArray();
        for (PsiClass psiClass : javaFile.getClasses()) {
            writeClass(json, psiClass, document, file);
        }
        json.endArray();
        json.endObject();
    }

    private void writeClass(JsonWriter json, PsiClass psiClass, Document document, VirtualFile file) {
        json.beginObject();
        json.name("id").value(classId(psiClass));
        json.name("kind").value(classKind(psiClass));
        json.name("name").value(psiClass.getName());
        json.name("qualifiedName").value(psiClass.getQualifiedName());
        json.name("file").value(relativePath(file));
        writeRange(json, psiClass, document);
        json.name("annotations").beginArray();
        for (PsiAnnotation annotation : psiClass.getAnnotations()) {
            json.value(annotationName(annotation));
        }
        json.endArray();
        json.name("extends").beginArray();
        for (PsiClass superClass : psiClass.getSupers()) {
            if (!"java.lang.Object".equals(superClass.getQualifiedName())) {
                json.value(classId(superClass));
            }
        }
        json.endArray();
        json.name("implements").beginArray();
        for (PsiClass anInterface : psiClass.getInterfaces()) {
            json.value(classId(anInterface));
        }
        json.endArray();
        json.name("fields").beginArray();
        for (PsiField field : psiClass.getFields()) {
            writeField(json, field, document, file);
        }
        json.endArray();
        json.name("methods").beginArray();
        for (PsiMethod method : psiClass.getMethods()) {
            writeMethod(json, method, document, file);
        }
        json.endArray();
        json.name("innerClasses").beginArray();
        for (PsiClass innerClass : psiClass.getInnerClasses()) {
            writeClass(json, innerClass, document, file);
        }
        json.endArray();
        json.endObject();
    }

    private void writeField(JsonWriter json, PsiField field, Document document, VirtualFile file) {
        json.beginObject();
        json.name("id").value(classId(field.getContainingClass()) + "#" + field.getName());
        json.name("name").value(field.getName());
        json.name("type").value(field.getType().getCanonicalText());
        json.name("file").value(relativePath(file));
        writeRange(json, field, document);
        json.name("annotations").beginArray();
        for (PsiAnnotation annotation : field.getAnnotations()) {
            json.value(annotationName(annotation));
        }
        json.endArray();
        json.endObject();
    }

    private void writeMethod(JsonWriter json, PsiMethod method, Document document, VirtualFile file) {
        json.beginObject();
        json.name("id").value(methodId(method));
        json.name("name").value(method.getName());
        json.name("signature").value(signature(method));
        json.name("returnType").value(returnType(method));
        json.name("constructor").value(method.isConstructor());
        json.name("file").value(relativePath(file));
        writeRange(json, method, document);
        json.name("sourceSnippet").value(abbreviate(safeText(method.getText()), 1200));
        json.name("parameters").beginArray();
        for (PsiParameter parameter : method.getParameterList().getParameters()) {
            json.beginObject();
            json.name("name").value(parameter.getName());
            json.name("type").value(parameter.getType().getCanonicalText());
            json.name("annotations").beginArray();
            for (PsiAnnotation annotation : parameter.getAnnotations()) {
                json.value(annotationName(annotation));
            }
            json.endArray();
            json.endObject();
        }
        json.endArray();
        json.name("annotations").beginArray();
        for (PsiAnnotation annotation : method.getAnnotations()) {
            json.value(annotationName(annotation));
        }
        json.endArray();
        json.name("calls").beginArray();
        for (MethodCall call : collectCalls(method, document)) {
            json.beginObject();
            json.name("methodName").value(call.methodName);
            json.name("qualifier").value(call.qualifier);
            json.name("targetMethod").value(call.targetMethod);
            json.name("line").value(call.line);
            json.name("confidence").value(call.targetMethod == null ? 0.45 : 0.92);
            json.name("source").value(call.targetMethod == null ? "psi-unresolved" : "psi-resolved");
            json.endObject();
        }
        json.endArray();
        json.endObject();
    }

    private List<MethodCall> collectCalls(PsiMethod owner, Document document) {
        List<MethodCall> calls = new ArrayList<>();
        owner.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@org.jetbrains.annotations.NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                PsiReferenceExpression methodExpression = expression.getMethodExpression();
                PsiMethod resolved = expression.resolveMethod();
                PsiExpression qualifierExpression = methodExpression.getQualifierExpression();
                calls.add(new MethodCall(
                        methodExpression.getReferenceName(),
                        qualifierExpression == null ? null : qualifierExpression.getText(),
                        resolved == null ? null : methodId(resolved),
                        lineOrNull(expression, document)
                ));
            }
        });
        return calls;
    }

    private void writeRange(JsonWriter json, PsiElement element, Document document) {
        TextRange range = element.getTextRange();
        if (document == null || range == null) {
            json.name("startLine").value((Integer) null);
            json.name("endLine").value((Integer) null);
            return;
        }

        json.name("startLine").value(document.getLineNumber(range.getStartOffset()) + 1);
        int endOffset = Math.max(range.getStartOffset(), range.getEndOffset() - 1);
        json.name("endLine").value(document.getLineNumber(endOffset) + 1);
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

    private String sourceRoot(VirtualFile file) {
        VirtualFile root = fileIndex.getSourceRootForFile(file);
        return root == null ? null : relativePath(root);
    }

    private String classKind(PsiClass psiClass) {
        if (psiClass.isAnnotationType()) {
            return "annotation";
        }
        if (psiClass.isEnum()) {
            return "enum";
        }
        if (psiClass.isInterface()) {
            return "interface";
        }
        if (psiClass.isRecord()) {
            return "record";
        }
        return "class";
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
        return classId(containingClass) + "#" + signature(method);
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

    private String returnType(PsiMethod method) {
        PsiType returnType = method.getReturnType();
        return returnType == null ? null : returnType.getCanonicalText();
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

    private String annotationName(PsiAnnotation annotation) {
        String qualifiedName = annotation.getQualifiedName();
        return qualifiedName == null ? annotation.getText() : qualifiedName;
    }

    private String gitCommit() {
        String basePath = project.getBasePath();
        if (basePath == null) {
            return null;
        }
        try {
            Process process = new ProcessBuilder("git", "-C", basePath, "rev-parse", "HEAD")
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(3, TimeUnit.SECONDS) || process.exitValue() != 0) {
                return null;
            }
            return new String(process.getInputStream().readAllBytes()).trim();
        } catch (Exception ignored) {
            return null;
        }
    }

    private record MethodCall(String methodName, String qualifier, String targetMethod, Integer line) {
    }
}
