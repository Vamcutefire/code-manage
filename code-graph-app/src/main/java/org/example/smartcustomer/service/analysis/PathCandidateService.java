package org.example.smartcustomer.service.analysis;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class PathCandidateService {

    public List<PathCandidate> buildCandidates(AnalysisSessionState state) {
        List<PathCandidate> candidates = new ArrayList<>();
        if (state == null || state.getBranchPoints() == null || state.getBranchPoints().isEmpty()) {
            PathCandidate path = basePath("path-default", "默认调用路径", state);
            candidates.add(path);
            return candidates;
        }

        if (state.getBranchPoints().size() > 1) {
            buildCombinationCandidates(state, candidates);
            return candidates;
        }

        for (BranchPoint branch : state.getBranchPoints()) {
            String value = state.getKnownFacts().get(branch.getRequiredFactKey());
            if (value == null || value.isBlank()) {
                PathCandidate truePath = basePath("path-" + branch.getId() + "-true", branch.getTruePathLabel(), state);
                truePath.setBranchPointId(branch.getId());
                truePath.setAssumption(branch.getRequiredFactKey() + "=true");
                truePath.getMissingFacts().add(branch.getRequiredFactKey());
                if (branch.getTrueTargetMethod() != null) truePath.getMethods().add(branch.getTrueTargetMethod());
                candidates.add(truePath);

                PathCandidate falsePath = basePath("path-" + branch.getId() + "-false", branch.getFalsePathLabel(), state);
                falsePath.setBranchPointId(branch.getId());
                falsePath.setAssumption(branch.getRequiredFactKey() + "=false");
                falsePath.getMissingFacts().add(branch.getRequiredFactKey());
                if (branch.getFalseTargetMethod() != null) falsePath.getMethods().add(branch.getFalseTargetMethod());
                candidates.add(falsePath);
            } else {
                boolean truthy = "true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value);
                PathCandidate path = basePath("path-" + branch.getId() + "-" + truthy, truthy ? branch.getTruePathLabel() : branch.getFalsePathLabel(), state);
                path.setBranchPointId(branch.getId());
                path.setAssumption(branch.getRequiredFactKey() + "=" + value);
                candidates.add(path);
            }
        }
        return candidates;
    }

    private void buildCombinationCandidates(AnalysisSessionState state, List<PathCandidate> candidates) {
        List<List<BranchChoice>> choices = new ArrayList<>();
        for (BranchPoint branch : state.getBranchPoints()) {
            String value = state.getKnownFacts().get(branch.getRequiredFactKey());
            List<BranchChoice> branchChoices = new ArrayList<>();
            if (value == null || value.isBlank()) {
                branchChoices.add(new BranchChoice(branch, "true", branch.getTruePathLabel()));
                branchChoices.add(new BranchChoice(branch, "false", branch.getFalsePathLabel()));
            } else {
                boolean truthy = "true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value) || "是".equals(value);
                branchChoices.add(new BranchChoice(branch, String.valueOf(truthy), truthy ? branch.getTruePathLabel() : branch.getFalsePathLabel()));
            }
            choices.add(branchChoices);
        }
        expand(state, candidates, choices, 0, new ArrayList<>());
    }

    private void expand(AnalysisSessionState state, List<PathCandidate> candidates,
                        List<List<BranchChoice>> choices, int index, List<BranchChoice> selected) {
        if (index == choices.size()) {
            PathCandidate path = basePath("path-combo-" + (candidates.size() + 1), "组合路径 " + (candidates.size() + 1), state);
            List<String> assumptions = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (BranchChoice choice : selected) {
                assumptions.add(choice.branch.getRequiredFactKey() + "=" + choice.value);
                labels.add(choice.label == null || choice.label.isBlank()
                    ? choice.branch.getRequiredFactKey() + "=" + choice.value : choice.label);
                path.getMissingFacts().add(choice.branch.getRequiredFactKey());
                if ("true".equals(choice.value) && choice.branch.getTrueTargetMethod() != null) {
                    path.getMethods().add(choice.branch.getTrueTargetMethod());
                }
                if ("false".equals(choice.value) && choice.branch.getFalseTargetMethod() != null) {
                    path.getMethods().add(choice.branch.getFalseTargetMethod());
                }
            }
            path.setAssumption(String.join(";", assumptions));
            path.setLabel(String.join(" + ", labels));
            candidates.add(path);
            return;
        }
        for (BranchChoice choice : choices.get(index)) {
            selected.add(choice);
            expand(state, candidates, choices, index + 1, selected);
            selected.remove(selected.size() - 1);
        }
    }

    private static class BranchChoice {
        private final BranchPoint branch;
        private final String value;
        private final String label;

        private BranchChoice(BranchPoint branch, String value, String label) {
            this.branch = branch;
            this.value = value;
            this.label = label;
        }
    }

    private PathCandidate basePath(String pathId, String label, AnalysisSessionState state) {
        PathCandidate path = new PathCandidate();
        path.setPathId(pathId);
        path.setLabel(label == null || label.isBlank() ? pathId : label);
        if (state != null && state.getSelectedEntryPoint() != null && !state.getSelectedEntryPoint().isBlank()) {
            path.getMethods().add(state.getSelectedEntryPoint());
        }
        return path;
    }
}
