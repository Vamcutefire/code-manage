package com.codex.codeindex;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.VcsRoot;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class ExportCodeIndexAction extends AnAction {
    private static final Logger LOG = Logger.getInstance(ExportCodeIndexAction.class);

    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setEnabled(event.getProject() != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getData(CommonDataKeys.PROJECT);
        if (project == null) {
            return;
        }

        DumbService.getInstance(project).runWhenSmart(() ->
                ProgressManager.getInstance().run(new Task.Backgroundable(project, "Exporting Code Index", false) {
                    @Override
                    public void run(@NotNull ProgressIndicator indicator) {
                        try {
                            String json = ReadAction.compute(() -> new JavaCodeIndexExporter(project).export(indicator));
                            Path outputPath = outputPath(project);
                            Files.createDirectories(outputPath.getParent());
                            Files.writeString(outputPath, json, StandardCharsets.UTF_8);
                            String systemJson = ReadAction.compute(() -> new SystemIndexExporter(project).export(indicator));
                            Path systemOutputPath = outputPath(project, "system_index.json");
                            Files.writeString(systemOutputPath, systemJson, StandardCharsets.UTF_8);
                            String knowledgeGraphJson = ReadAction.compute(() -> new KnowledgeGraphExporter(project).export(indicator));
                            Path knowledgeGraphOutputPath = outputPath(project, "knowledge_graph.json");
                            Files.writeString(knowledgeGraphOutputPath, knowledgeGraphJson, StandardCharsets.UTF_8);
                            String intentSeedJson = ReadAction.compute(() -> new IntentSeedExporter(project).export(indicator));
                            Path intentSeedOutputPath = outputPath(project, "intent_seed.json");
                            Files.writeString(intentSeedOutputPath, intentSeedJson, StandardCharsets.UTF_8);
                            String externalCallsJson = ReadAction.compute(() -> new ExternalCallsExporter(project).export(indicator));
                            Path externalCallsOutputPath = outputPath(project, "external_calls.json");
                            Files.writeString(externalCallsOutputPath, externalCallsJson, StandardCharsets.UTF_8);
                            String configCatalogJson = ReadAction.compute(() -> new ConfigCatalogExporter(project).export(indicator));
                            Path configCatalogOutputPath = outputPath(project, "config_catalog.json");
                            Files.writeString(configCatalogOutputPath, configCatalogJson, StandardCharsets.UTF_8);
                            ApplicationManager.getApplication().invokeLater(() ->
                                    Messages.showInfoMessage(project, "Indexes exported to:\n" + outputPath + "\n" + systemOutputPath + "\n" + knowledgeGraphOutputPath + "\n" + intentSeedOutputPath + "\n" + externalCallsOutputPath + "\n" + configCatalogOutputPath, "Code Index Exporter")
                            );
                        } catch (Exception ex) {
                            LOG.warn("Failed to export code index", ex);
                            ApplicationManager.getApplication().invokeLater(() ->
                                    Messages.showErrorDialog(project, ex.getMessage(), "Code Index Exporter")
                            );
                        }
                    }
                })
        );
    }

    private static Path outputPath(Project project) throws IOException {
        return outputPath(project, "code_index.json");
    }

    private static Path outputPath(Project project, String fileName) throws IOException {
        String basePath = project.getBasePath();
        if (basePath != null) {
            return Path.of(basePath, fileName);
        }

        VcsRoot[] roots = ProjectLevelVcsManager.getInstance(project).getAllVcsRoots();
        for (VcsRoot root : roots) {
            VirtualFile path = root.getPath();
            if (path != null) {
                return Path.of(path.getPath(), fileName);
            }
        }

        throw new IOException("Project base path is unavailable.");
    }
}
