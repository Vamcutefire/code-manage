package org.example.smartcustomer.service;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class EntityAliasResolver {

    private final KnowledgeGraphQueryService kgQueryService;

    public EntityAliasResolver(KnowledgeGraphQueryService kgQueryService) {
        this.kgQueryService = kgQueryService;
    }

    public List<String> resolveMethodLabels(String hint, int limit) {
        if (hint == null || hint.isBlank()) {
            return List.of();
        }
        List<String> labels = new ArrayList<>();
        for (String candidate : aliasCandidates(hint)) {
            for (String label : search(candidate, limit)) {
                if (!labels.contains(label)) {
                    labels.add(label);
                }
            }
        }
        return labels.size() > limit ? labels.subList(0, limit) : labels;
    }

    private List<String> search(String keyword, int limit) {
        try {
            return kgQueryService.searchNodes(keyword, "Method", limit).stream()
                .map(row -> (String) row.get("label"))
                .filter(label -> label != null && !label.isBlank())
                .collect(Collectors.toList());
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<String> aliasCandidates(String hint) {
        List<String> candidates = new ArrayList<>();
        String clean = hint.trim();
        candidates.add(clean);

        String normalized = normalizeJavaStyleMethod(clean);
        if (!candidates.contains(normalized)) {
            candidates.add(normalized);
        }

        String simple = simpleClassMethodAlias(clean);
        if (!candidates.contains(simple)) {
            candidates.add(simple);
        }
        return candidates;
    }

    private String normalizeJavaStyleMethod(String clean) {
        if (clean.contains("#")) {
            return clean;
        }
        int idx = clean.lastIndexOf('.');
        if (idx <= 0 || idx >= clean.length() - 1) {
            return clean;
        }
        return clean.substring(0, idx) + "#" + clean.substring(idx + 1);
    }

    private String simpleClassMethodAlias(String clean) {
        if (clean.contains("#")) {
            String owner = clean.substring(0, clean.indexOf('#'));
            String method = clean.substring(clean.indexOf('#') + 1);
            String simpleOwner = owner.substring(owner.lastIndexOf('.') + 1);
            return simpleOwner + "#" + method;
        }
        String[] parts = clean.split("\\.");
        if (parts.length < 2) {
            return clean;
        }
        String className = parts[parts.length - 2];
        String methodName = parts[parts.length - 1];
        return className + "#" + methodName;
    }
}
