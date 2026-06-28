package org.example.smartcustomer.service;

import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.client.QdrantVectorClient;
import org.example.smartcustomer.config.CodeIndexConfig;
import org.example.smartcustomer.service.InteractiveAnalysisService.CallChainNode;
import org.example.smartcustomer.service.InteractiveAnalysisService.CallChainTree;
import org.example.smartcustomer.service.InteractiveAnalysisService.CodeSnippet;
import org.example.smartcustomer.service.analysis.BranchPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InteractiveAnalysisServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void endpointInventoryQuestionReturnsAllGraphEndpoints() {
        KnowledgeGraphQueryService kgQueryService = mock(KnowledgeGraphQueryService.class);
        when(kgQueryService.findEndpoints("", 200)).thenReturn(List.of(
            Map.of(
                "endpoint", "GET /query",
                "handler", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest, javax.servlet.http.HttpServletRequest)",
                "handlerType", "Method"),
            Map.of(
                "endpoint", "GET /av/query",
                "handler", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest, javax.servlet.http.HttpServletRequest)",
                "handlerType", "Method")
        ));

        InteractiveAnalysisService service = new InteractiveAnalysisService(
            mock(DashScopeClient.class),
            mock(CodeRagService.class),
            kgQueryService,
            mock(KnowledgeManagementService.class),
            mock(QdrantVectorClient.class),
            null,
            new CodeIndexConfig()
        );

        InteractiveAnalysisService.EntryPointResult result = service.findEntryPoints("系统有哪些API端点");

        assertEquals(2, result.getEntryPoints().size());
        assertTrue(result.getEntryPoints().stream().anyMatch(entry ->
            "GET /query".equals(entry.getEndpoint())
                && entry.getMethodLabel().contains("AvApi#query")));
        assertTrue(result.getEntryPoints().stream().anyMatch(entry ->
            "GET /av/query".equals(entry.getEndpoint())
                && entry.getMethodLabel().contains("AvApi#query")));
    }

    @Test
    void businessDomainEndpointInventoryDoesNotReturnAllEndpoints() {
        KnowledgeGraphQueryService kgQueryService = mock(KnowledgeGraphQueryService.class);
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        org.example.smartcustomer.entity.IntentDict intent = new org.example.smartcustomer.entity.IntentDict();
        intent.setIntent("余位查询");
        intent.setKeywords("余位,实时余位");
        when(kmService.matchIntents("ats-avd", "找到查询余位相关的所有接口")).thenReturn(List.of(intent));
        when(kgQueryService.findEndpoints("余位查询", 200)).thenReturn(List.of(
            Map.of(
                "endpoint", "GET /query",
                "handler", "com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)",
                "handlerType", "Method")
        ));

        InteractiveAnalysisService service = new InteractiveAnalysisService(
            mock(DashScopeClient.class),
            mock(CodeRagService.class),
            kgQueryService,
            kmService,
            mock(QdrantVectorClient.class),
            null,
            new CodeIndexConfig()
        );

        InteractiveAnalysisService.EntryPointResult result = service.findEntryPoints("找到查询余位相关的所有接口");

        assertEquals(1, result.getEntryPoints().size());
        assertEquals("business_domain", result.getRoute().getScope());
        assertEquals("GET /query", result.getEntryPoints().get(0).getEndpoint());
    }

    @Test
    void businessDomainEndpointInventoryUsesIntentDictionaryWhenGraphKeywordMisses() {
        KnowledgeGraphQueryService kgQueryService = mock(KnowledgeGraphQueryService.class);
        KnowledgeManagementService kmService = mock(KnowledgeManagementService.class);
        org.example.smartcustomer.entity.IntentDict intent = new org.example.smartcustomer.entity.IntentDict();
        intent.setIntent("余位查询");
        intent.setKeywords("余位,查询余位");
        intent.setEntryPoints("[{\"methodLabel\":\"com.tuniu.avd.web.api.AvApi#query(com.tuniu.avd.intf.dto.av.AvRequest)\",\"endpoint\":\"GET /query\"}]");
        when(kmService.matchIntents("ats-avd", "找到查询余位相关的所有接口")).thenReturn(List.of(intent));
        when(kgQueryService.findEndpoints("查询余位", 200)).thenReturn(List.of());
        when(kgQueryService.findEndpoints("余位", 200)).thenReturn(List.of());

        InteractiveAnalysisService service = new InteractiveAnalysisService(
            mock(DashScopeClient.class),
            mock(CodeRagService.class),
            kgQueryService,
            kmService,
            mock(QdrantVectorClient.class),
            null,
            new CodeIndexConfig()
        );

        InteractiveAnalysisService.EntryPointResult result = service.findEntryPoints("找到查询余位相关的所有接口");

        assertEquals(1, result.getEntryPoints().size());
        assertEquals("GET /query", result.getEntryPoints().get(0).getEndpoint());
        assertTrue(result.getEntryPoints().get(0).getMethodLabel().contains("AvApi#query"));
        assertEquals("business_domain", result.getRoute().getScope());
    }

    @Test
    void keySnippetsFallBackToCodeIndexWhenSemanticSearchMisses() throws Exception {
        String entry = "com.example.Api#query()";
        String facade = "com.example.AvFacadeService#av(com.example.AvRequest)";
        Path codeIndex = tempDir.resolve("code_index.json");
        Files.writeString(codeIndex, "{"
            + "\"classes\":[{\"methods\":["
            + "{\"label\":\"" + facade + "\","
            + "\"sourceSnippet\":\"public Result av(AvRequest request) { return avQueryService.avFromCache(request); }\"}"
            + "]}]}", StandardCharsets.UTF_8);

        CodeIndexConfig config = new CodeIndexConfig();
        config.setCodeIndexPath(codeIndex.toString());
        DashScopeClient dashScopeClient = mock(DashScopeClient.class);
        QdrantVectorClient qdrantClient = mock(QdrantVectorClient.class);
        when(dashScopeClient.embed("Api.query()")).thenReturn(List.of(0.1f));
        when(qdrantClient.searchSemanticDocs(List.of(0.1f), 20)).thenReturn(List.of());

        InteractiveAnalysisService service = new InteractiveAnalysisService(
            dashScopeClient,
            mock(CodeRagService.class),
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class),
            qdrantClient,
            null,
            config
        );

        CallChainNode root = node(entry, node(facade));
        CallChainTree tree = new CallChainTree();
        tree.setRoot(root);

        Method method = InteractiveAnalysisService.class
            .getDeclaredMethod("getKeyCodeSnippets", String.class, CallChainTree.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<CodeSnippet> snippets = (List<CodeSnippet>) method.invoke(service, entry, tree);

        assertTrue(snippets.stream().anyMatch(s ->
            facade.equals(s.getMethodLabel()) && s.getCode().contains("avFromCache")));
    }

    @Test
    void keySnippetsAcceptCodeIndexMethodIdField() throws Exception {
        String entry = "com.example.Api#query()";
        String facade = "com.example.AvFacadeService#av(com.example.AvRequest)";
        Path codeIndex = tempDir.resolve("code_index.json");
        Files.writeString(codeIndex, "{"
            + "\"classes\":[{\"methods\":["
            + "{\"id\":\"" + facade + "\","
            + "\"sourceSnippet\":\"public Result av(AvRequest request) { return avQueryService.avFromCache(request); }\"}"
            + "]}]}", StandardCharsets.UTF_8);

        CodeIndexConfig config = new CodeIndexConfig();
        config.setCodeIndexPath(codeIndex.toString());
        DashScopeClient dashScopeClient = mock(DashScopeClient.class);
        QdrantVectorClient qdrantClient = mock(QdrantVectorClient.class);
        when(dashScopeClient.embed("Api.query()")).thenReturn(List.of(0.1f));
        when(qdrantClient.searchSemanticDocs(List.of(0.1f), 20)).thenReturn(List.of());

        InteractiveAnalysisService service = new InteractiveAnalysisService(
            dashScopeClient,
            mock(CodeRagService.class),
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class),
            qdrantClient,
            null,
            config
        );

        CallChainTree tree = new CallChainTree();
        tree.setRoot(node(entry, node(facade)));

        Method method = InteractiveAnalysisService.class
            .getDeclaredMethod("getKeyCodeSnippets", String.class, CallChainTree.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<CodeSnippet> snippets = (List<CodeSnippet>) method.invoke(service, entry, tree);

        assertTrue(snippets.stream().anyMatch(s ->
            facade.equals(s.getMethodLabel()) && s.getCode().contains("avFromCache")));
    }

    @Test
    void keySnippetsKeepNearBusinessServiceMethodsAheadOfNoisyLeaves() throws Exception {
        String entry = "com.example.Api#query()";
        String facade = "com.example.AvFacadeService#av(com.example.AvRequest)";
        Path codeIndex = tempDir.resolve("code_index.json");
        Files.writeString(codeIndex, "{"
            + "\"classes\":[{\"methods\":["
            + "{\"methodLabel\":\"" + facade + "\","
            + "\"sourceSnippet\":\"public Result av(AvRequest request) { return avQueryService.avFromCache(request); }\"}"
            + "]}]}", StandardCharsets.UTF_8);

        CodeIndexConfig config = new CodeIndexConfig();
        config.setCodeIndexPath(codeIndex.toString());
        DashScopeClient dashScopeClient = mock(DashScopeClient.class);
        QdrantVectorClient qdrantClient = mock(QdrantVectorClient.class);
        when(dashScopeClient.embed("Api.query()")).thenReturn(List.of(0.1f));
        when(qdrantClient.searchSemanticDocs(List.of(0.1f), 20)).thenReturn(List.of());

        InteractiveAnalysisService service = new InteractiveAnalysisService(
            dashScopeClient,
            mock(CodeRagService.class),
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class),
            qdrantClient,
            null,
            config
        );

        CallChainNode[] noisyLeaves = new CallChainNode[20];
        for (int i = 0; i < noisyLeaves.length; i++) {
            noisyLeaves[i] = node("com.example.dto.Value#get" + i + "()");
        }
        CallChainNode root = node(entry, concat(new CallChainNode[]{node(facade)}, noisyLeaves));
        CallChainTree tree = new CallChainTree();
        tree.setRoot(root);

        Method method = InteractiveAnalysisService.class
            .getDeclaredMethod("getKeyCodeSnippets", String.class, CallChainTree.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<CodeSnippet> snippets = (List<CodeSnippet>) method.invoke(service, entry, tree);

        assertTrue(snippets.stream().anyMatch(s -> facade.equals(s.getMethodLabel())));
    }

    @Test
    void branchDetectionUsesFullCodeIndexSourceInsteadOfTruncatedSnippet() throws Exception {
        String entry = "com.example.AvApi#query(com.example.AvRequest)";
        String padding = "String ignored = \"x\";\n".repeat(80);
        Path codeIndex = tempDir.resolve("code_index.json");
        Files.writeString(codeIndex, "{"
            + "\"classes\":[{\"methods\":["
            + "{\"methodLabel\":\"" + entry + "\","
            + "\"sourceSnippet\":\"public Result query(AvRequest request) {\\n"
            + padding.replace("\n", "\\n").replace("\"", "\\\"")
            + "if (request.isOn(AvOption.combineWithFlt)) { return combine.av(request); }\\n"
            + "return facade.av(request);\\n}\"}"
            + "]}]}", StandardCharsets.UTF_8);

        CodeIndexConfig config = new CodeIndexConfig();
        config.setCodeIndexPath(codeIndex.toString());
        InteractiveAnalysisService service = new InteractiveAnalysisService(
            mock(DashScopeClient.class),
            mock(CodeRagService.class),
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class),
            mock(QdrantVectorClient.class),
            null,
            config
        );

        Method method = InteractiveAnalysisService.class
            .getDeclaredMethod("detectBranchPoints", String.class, List.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<BranchPoint> points = (List<BranchPoint>) method.invoke(service, entry, List.of());

        assertTrue(points.stream().anyMatch(point ->
            "request.options.combineWithFlt".equals(point.getRequiredFactKey())));
    }

    @Test
    void branchDetectionFallsBackToSourceFileWhenCodeIndexSnippetIsTruncated() throws Exception {
        String entry = "com.example.AvApi#query(com.example.AvRequest)";
        Path sourceDir = tempDir.resolve("src/main/java/com/example");
        Files.createDirectories(sourceDir);
        Path sourceFile = sourceDir.resolve("AvApi.java");
        Files.writeString(sourceFile,
            "package com.example;\n"
                + "class AvApi {\n"
                + "  Object query(AvRequest request) {\n"
                + "    String before = \"truncated\";\n"
                + "    if (request.isOn(AvOption.combineWithFlt)) { return combine.av(request); }\n"
                + "    return facade.av(request);\n"
                + "  }\n"
                + "}\n",
            StandardCharsets.UTF_8);
        Path codeIndex = tempDir.resolve("code_index.json");
        Files.writeString(codeIndex, "{"
            + "\"projectBasePath\":\"" + tempDir.toString().replace("\\", "\\\\") + "\","
            + "\"classes\":[{\"methods\":["
            + "{\"id\":\"" + entry + "\","
            + "\"file\":\"src/main/java/com/example/AvApi.java\","
            + "\"startLine\":3,"
            + "\"endLine\":7,"
            + "\"sourceSnippet\":\"Object query(AvRequest request) { String before = ...\"}"
            + "]}]}", StandardCharsets.UTF_8);

        CodeIndexConfig config = new CodeIndexConfig();
        config.setCodeIndexPath(codeIndex.toString());
        InteractiveAnalysisService service = new InteractiveAnalysisService(
            mock(DashScopeClient.class),
            mock(CodeRagService.class),
            mock(KnowledgeGraphQueryService.class),
            mock(KnowledgeManagementService.class),
            mock(QdrantVectorClient.class),
            null,
            config
        );

        Method method = InteractiveAnalysisService.class
            .getDeclaredMethod("detectBranchPoints", String.class, List.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<BranchPoint> points = (List<BranchPoint>) method.invoke(service, entry, List.of());

        assertTrue(points.stream().anyMatch(point ->
            "request.options.combineWithFlt".equals(point.getRequiredFactKey())));
    }

    private CallChainNode node(String label, CallChainNode... children) {
        CallChainNode node = new CallChainNode();
        node.setMethodLabel(label);
        node.setChildren(List.of(children));
        return node;
    }

    private CallChainNode[] concat(CallChainNode[] first, CallChainNode[] second) {
        CallChainNode[] result = new CallChainNode[first.length + second.length];
        System.arraycopy(first, 0, result, 0, first.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }
}
