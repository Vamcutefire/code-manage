package org.example.smartcustomer.service.analysis;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AnalysisOrchestrator {

    private final AnalysisSessionStore sessionStore;

    public AnalysisOrchestrator(AnalysisSessionStore sessionStore) {
        this.sessionStore = sessionStore;
    }

    public AnalysisNextStep resolveNext(String conversationId,
                                        Map<String, String> facts,
                                        String selectedPathId) {
        AnalysisSessionState state = sessionStore.get(conversationId);
        List<PathCandidate> candidates = state == null ? List.of() : state.getPathCandidates();
        List<UnknownFact> unknownFacts = state == null ? List.of() : state.getUnknownFacts();

        AnalysisNextStep step = new AnalysisNextStep();
        step.setPathCandidates(candidates);

        if (selectedPathId != null && !selectedPathId.isBlank()) {
            step.setNextAction("PATH_SELECTED");
            step.setSelectedPathId(selectedPathId);
            step.setMessage("已选择路径，开始继续分析");
            return step;
        }

        PathCandidate matched = findMatchingPath(candidates, facts);
        if (matched != null) {
            step.setNextAction("PATH_SELECTED");
            step.setSelectedPathId(matched.getPathId());
            step.setMessage("已根据补充条件匹配路径: " + matched.getLabel());
            return step;
        }

        List<UnknownFact> missing = missingFacts(unknownFacts, facts);
        if (!hasSubmittedFacts(facts) && !missing.isEmpty()) {
            step.setNextAction("FACTS_REQUIRED");
            step.setMissingFacts(missing);
            step.setMessage("当前可补充的数据如下；如果没有更多数据，也可以继续选择候选路径分析");
            return step;
        }

        if (!candidates.isEmpty()) {
            step.setMissingFacts(missing);
            if (candidates.size() == 1) {
                step.setNextAction("PATH_SELECTED");
                step.setSelectedPathId(candidates.get(0).getPathId());
                step.setMessage("已记录可提供的条件；剩余参数可稍后补充，开始继续分析");
                return step;
            }
            step.setNextAction("PATH_CANDIDATES");
            step.setMessage("已记录可提供的条件；剩余参数可稍后补充，请选择一条路径继续分析");
            return step;
        }

        step.setMissingFacts(missing);
        step.setNextAction("LLM_ANALYZE");
        step.setMessage("已记录可提供的条件；剩余参数可稍后补充，开始继续分析");
        return step;
    }

    private boolean hasSubmittedFacts(Map<String, String> facts) {
        if (facts == null || facts.isEmpty()) {
            return false;
        }
        return facts.values().stream().anyMatch(value -> value != null && !value.isBlank());
    }

    private PathCandidate findMatchingPath(List<PathCandidate> candidates, Map<String, String> facts) {
        if (candidates == null || candidates.isEmpty() || facts == null || facts.isEmpty()) {
            return null;
        }
        Map<String, String> normalizedFacts = new LinkedHashMap<>();
        facts.forEach((key, value) -> normalizedFacts.put(key, normalizeFactValue(value)));

        return candidates.stream()
            .filter(path -> assumptionsMatch(path.getAssumption(), normalizedFacts))
            .findFirst()
            .orElse(null);
    }

    private boolean assumptionsMatch(String assumption, Map<String, String> normalizedFacts) {
        if (assumption == null || !assumption.contains("=")) return false;
        for (String part : assumption.split(";")) {
            int idx = part.indexOf('=');
            if (idx < 0) return false;
            String key = part.substring(0, idx);
            String value = normalizeFactValue(part.substring(idx + 1));
            if (!value.equals(normalizedFacts.get(key))) {
                return false;
            }
        }
        return true;
    }

    private List<UnknownFact> missingFacts(List<UnknownFact> unknownFacts, Map<String, String> facts) {
        if (unknownFacts == null || unknownFacts.isEmpty()) {
            return List.of();
        }
        Map<String, String> known = facts == null ? Map.of() : facts;
        return unknownFacts.stream()
            .filter(fact -> {
                String value = known.get(fact.getFactKey());
                return value == null || value.isBlank();
            })
            .collect(Collectors.toList());
    }

    private String normalizeFactValue(String value) {
        String text = value == null ? "" : value.trim().toLowerCase();
        if ("1".equals(text) || "true".equals(text) || "是".equals(text) || "开".equals(text)) {
            return "true";
        }
        if ("0".equals(text) || "false".equals(text) || "否".equals(text) || "关".equals(text)) {
            return "false";
        }
        return text;
    }
}
