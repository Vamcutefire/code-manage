package org.example.smartcustomer.service.analysis;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AnalysisSessionStore {

    private final Map<String, AnalysisSessionState> sessions = new ConcurrentHashMap<>();

    public void recordAnalysisResult(String conversationId,
                                     String methodLabel,
                                     String question,
                                     List<UnknownFact> unknownFacts,
                                     List<PathCandidate> pathCandidates) {
        if (conversationId == null || conversationId.isBlank()) {
            return;
        }
        AnalysisSessionState state = sessions.computeIfAbsent(conversationId, ignored -> new AnalysisSessionState());
        state.setConversationId(conversationId);
        state.setSelectedEntryPoint(methodLabel);
        state.setQuestion(question);
        state.setUnknownFacts(unknownFacts == null ? List.of() : unknownFacts);
        state.setPathCandidates(pathCandidates == null ? List.of() : pathCandidates);
    }

    public AnalysisSessionState get(String conversationId) {
        if (conversationId == null || conversationId.isBlank()) {
            return null;
        }
        return sessions.get(conversationId);
    }
}
