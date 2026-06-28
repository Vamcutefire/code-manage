package org.example.smartcustomer.frontend;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StaticIndexHtmlTest {

    private static final Path INDEX_HTML = Path.of("src/main/resources/static/index.html");

    @Test
    void chatMessagesAreAppendedToChatPanel() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("document.getElementById('messages').appendChild(div)"));
        assertFalse(html.contains("document.getElementById('kmPanel').appendChild(div)"));
    }

    @Test
    void sendButtonIsReEnabledWhenSendingFails() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("finally"));
        assertTrue(html.contains("btn.disabled = false"));
    }

    @Test
    void analysisRequestsCarryConversationIdWithoutUsingHistory() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("let currentConversationId"));
        assertTrue(html.contains("currentConversationId = data.conversationId"));
        assertTrue(html.contains("conversationId: currentConversationId"));
        assertFalse(html.contains("conversationHistory"));
    }

    @Test
    void apiBaseFallsBackToLocalServerWhenPageIsNotServedByApplication() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("function resolveApiBase()"));
        assertTrue(html.contains("return 'http://localhost:8080'"));
        assertTrue(html.contains("const API_BASE = resolveApiBase();"));
    }

    @Test
    void streamParserAcceptsSseDataLinesWithoutSpace() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("line.startsWith('data:')"));
        assertTrue(html.contains("line.substring(5).replace(/^ /, '')"));
        assertFalse(html.contains("line.startsWith('data: ')"));
    }

    @Test
    void deepStreamRendersLlmTokenEventsBeforeFinalResult() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("data.startsWith('[TOKEN]')"));
        assertTrue(html.contains("streamingAnalysis += data.substring(7)"));
        assertTrue(html.contains("streamingDiv.innerHTML"));
    }

    @Test
    void frontendCanPostResolveNextFactsAndPathId() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("/api/analyze/resolve-next"));
        assertTrue(html.contains("async function resolveNext(facts)"));
        assertTrue(html.contains("facts: facts"));
        assertTrue(html.contains("selectedPathId: currentPathId"));
        assertTrue(html.contains("pathId: currentPathId"));
        assertTrue(html.contains("function renderUnknownFacts"));
        assertTrue(html.contains("function renderPathCandidates"));
    }

    @Test
    void frontendCanParseMaterialAndRenderEditableFacts() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("/api/analyze/parse-facts"));
        assertTrue(html.contains("async function parseMaterialFacts"));
        assertTrue(html.contains("function renderParsedFacts"));
        assertTrue(html.contains("contenteditable"));
        assertTrue(html.contains("submitParsedFacts"));
    }

    @Test
    void frontendContinuesAnalysisAfterSubmittingFactsWhenPathMatches() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("let currentPathCandidates"));
        assertTrue(html.contains("function continueAfterFactSubmission"));
        assertTrue(html.contains("case 'PATH_SELECTED'"));
        assertTrue(html.contains("analyzePath(data.selectedPathId"));
        assertTrue(html.contains("currentPathCandidates = paths || []"));
    }

    @Test
    void frontendUsesResolveNextActionFromBackend() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("switch (data.nextAction)"));
        assertTrue(html.contains("case 'PATH_SELECTED'"));
        assertTrue(html.contains("case 'PATH_CANDIDATES'"));
        assertTrue(html.contains("case 'FACTS_REQUIRED'"));
        assertTrue(html.contains("data.selectedPathId"));
        assertFalse(html.contains("findMatchingPath(facts)"));
    }

    @Test
    void frontendExplainsMissingFactsWithReasonAndExampleWhenAvailable() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("function renderMissingFact"));
        assertTrue(html.contains("fact.reason"));
        assertTrue(html.contains("fact.example"));
        assertTrue(html.contains("影响:"));
        assertTrue(html.contains("示例:"));
    }

    @Test
    void entryPointListInvitesUsersToProvideInputsBeforeSelecting() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("如果你已经有本次请求入参"));
        assertTrue(html.contains("可以先粘贴到下一步的待确认数据区"));
    }

    @Test
    void chatShowsAnalysisStateTransitions() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("function renderStage"));
        assertTrue(html.contains("ENTRY_CANDIDATES"));
        assertTrue(html.contains("FACTS_REQUIRED"));
        assertTrue(html.contains("PATH_SELECTED"));
        assertTrue(html.contains("LLM_ANALYZING"));
    }

    @Test
    void importFormSupportsManualSystemMetadataAndCrossSystemFiles() throws Exception {
        String html = Files.readString(INDEX_HTML, StandardCharsets.UTF_8);

        assertTrue(html.contains("imp_aliases"));
        assertTrue(html.contains("imp_domains"));
        assertTrue(html.contains("imp_owner"));
        assertTrue(html.contains("imp_env"));
        assertTrue(html.contains("imp_externalCallsPath"));
        assertTrue(html.contains("imp_configCatalogPath"));
        assertTrue(html.contains("aliases: document.getElementById('imp_aliases').value.trim() || null"));
        assertTrue(html.contains("externalCallsPath: document.getElementById('imp_externalCallsPath').value.trim() || null"));
        assertTrue(html.contains("configCatalogPath: document.getElementById('imp_configCatalogPath').value.trim() || null"));
    }
}
