package org.example.smartcustomer.service.analysis.understanding;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.client.DashScopeClient;
import org.example.smartcustomer.client.QdrantVectorClient;
import org.example.smartcustomer.service.analysis.QuestionRoute;
import org.example.smartcustomer.service.analysis.QuestionUnderstandingResult;
import org.example.smartcustomer.service.analysis.trace.AnalysisTraceService;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
public class QuestionMemoryService {
    private static final double REUSE_THRESHOLD = 0.92;

    private final QuestionNormalizerService normalizerService;
    private final DashScopeClient dashScopeClient;
    private final QdrantVectorClient qdrantVectorClient;
    private final AnalysisTraceService analysisTraceService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public QuestionMemoryService(QuestionNormalizerService normalizerService,
                                 DashScopeClient dashScopeClient,
                                 QdrantVectorClient qdrantVectorClient,
                                 AnalysisTraceService analysisTraceService) {
        this.normalizerService = normalizerService;
        this.dashScopeClient = dashScopeClient;
        this.qdrantVectorClient = qdrantVectorClient;
        this.analysisTraceService = analysisTraceService;
    }

    public LookupResult lookup(String question) {
        QuestionNormalizerService.NormalizedQuestion normalized = normalizerService.normalize(question);
        recordTrace("QUESTION_NORMALIZE", "问题归一化", normalized.getNormalizedQuestion(), "QuestionNormalizer");
        LookupResult result = new LookupResult();
        result.setNormalizedQuestion(normalized);
        try {
            List<Float> vector = dashScopeClient.embed(normalized.getNormalizedQuestion());
            result.setEmbedVector(vector);  // 保存向量供下游复用
            List<QuestionMemoryRecord> candidates = qdrantVectorClient.searchQuestionMemory(vector, 3);
            recordTrace("QUESTION_MEMORY_SEARCH", "检索相似问题记忆",
                "命中 " + candidates.size() + " 条候选", "Qdrant question_understanding_memory");
            for (QuestionMemoryRecord candidate : candidates) {
                hydrateRoute(candidate);
            }
            result.setCandidates(candidates);
            Optional<QuestionMemoryRecord> reusable = candidates.stream()
                .filter(record -> "active".equals(record.getStatus()) || record.getStatus() == null || record.getStatus().isBlank())
                .filter(record -> record.getRoute() != null)
                .filter(record -> record.getSimilarity() >= REUSE_THRESHOLD)
                .findFirst();
            if (reusable.isPresent()) {
                QuestionMemoryRecord record = reusable.get();
                recordTrace("QUESTION_MEMORY_HIT", "复用历史问题理解",
                    "相似度 " + Math.round(record.getSimilarity() * 100) + "%，历史问题：" + record.getRawQuestion(),
                    "Qdrant question_understanding_memory");
                touch(record, vector);
                result.setHit(record);
            } else {
                recordTrace("QUESTION_MEMORY_MISS", "未复用历史问题理解",
                    "最高相似度 " + highestSimilarity(candidates), "Qdrant question_understanding_memory");
            }
        } catch (Exception e) {
            recordTrace("QUESTION_MEMORY_UNAVAILABLE", "问题记忆不可用", e.getMessage(), "Qdrant/Embedding");
            log.debug("问题记忆检索失败: {}", e.getMessage());
        }
        return result;
    }

    public void remember(String question,
                         QuestionNormalizerService.NormalizedQuestion normalized,
                         QuestionRoute route) {
        if (route == null || normalized == null || normalized.getNormalizedQuestion() == null
            || normalized.getNormalizedQuestion().isBlank()) {
            return;
        }
        try {
            List<Float> vector = dashScopeClient.embed(normalized.getNormalizedQuestion());
            long now = System.currentTimeMillis();
            QuestionMemoryRecord record = new QuestionMemoryRecord();
            record.setId(id(normalized.getNormalizedQuestion()));
            record.setRawQuestion(question);
            record.setNormalizedQuestion(normalized.getNormalizedQuestion());
            record.setRoute(route);
            record.setHitCount(0);
            record.setCreatedAt(now);
            record.setLastHitAt(now);
            record.setLastVerifiedAt(now);
            record.setStatus("active");
            String routeJson = objectMapper.writeValueAsString(route);
            record.setRouteJson(routeJson);
            qdrantVectorClient.upsertQuestionMemory(record, vector, routeJson);
            recordTrace("QUESTION_MEMORY_WRITE", "写入问题理解记忆",
                route.getTaskType() + "." + route.getTargetType(), "Qdrant question_understanding_memory");
        } catch (Exception e) {
            recordTrace("QUESTION_MEMORY_WRITE_FAILED", "写入问题理解记忆失败", e.getMessage(), "Qdrant/Embedding");
            log.debug("写入问题记忆失败: {}", e.getMessage());
        }
    }

    public QuestionUnderstandingResult toUnderstanding(QuestionMemoryRecord record) {
        QuestionRoute route = record == null ? null : record.getRoute();
        if (route == null) {
            return QuestionUnderstandingResult.unavailable("问题记忆缺少 route");
        }
        QuestionUnderstandingResult result = new QuestionUnderstandingResult();
        result.setTaskType(route.getTaskType());
        result.setTargetType(route.getTargetType());
        result.setBusinessTerms(route.getBusinessTerms());
        result.setEntityHints(route.getEntityHints());
        result.setPossibleActions(route.getPossibleActions());
        result.setPossibleTarget(route.getPossibleTarget());
        result.setScope(route.getScope());
        result.setConfidence(Math.min(0.96, Math.max(route.getConfidence(), record.getSimilarity())));
        result.setNeedsClarification(route.isNeedsClarification());
        result.setClarificationQuestions(route.getClarificationQuestions());
        result.getReasons().add("复用相似历史问题理解，相似度 " + Math.round(record.getSimilarity() * 100) + "%");
        result.getReasons().addAll(route.getReasons());
        return result;
    }

    private void touch(QuestionMemoryRecord record, List<Float> vector) {
        try {
            record.setHitCount(record.getHitCount() + 1);
            record.setLastHitAt(System.currentTimeMillis());
            qdrantVectorClient.upsertQuestionMemory(record, vector, record.getRouteJson());
        } catch (Exception e) {
            log.debug("更新问题记忆命中信息失败: {}", e.getMessage());
        }
    }

    private void hydrateRoute(QuestionMemoryRecord record) {
        if (record == null || record.getRouteJson() == null || record.getRouteJson().isBlank()) {
            return;
        }
        try {
            record.setRoute(objectMapper.readValue(record.getRouteJson(), QuestionRoute.class));
        } catch (Exception e) {
            record.setStatus("stale");
            record.setDriftMessage("route JSON 解析失败: " + e.getMessage());
        }
    }

    private String highestSimilarity(List<QuestionMemoryRecord> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return "0%";
        }
        double score = candidates.stream().mapToDouble(QuestionMemoryRecord::getSimilarity).max().orElse(0.0);
        return Math.round(score * 100) + "%";
    }

    private String id(String normalizedQuestion) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(normalizedQuestion.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.substring(0, 32);
        } catch (Exception e) {
            return String.valueOf(normalizedQuestion.hashCode());
        }
    }

    private void recordTrace(String stage, String title, String detail, String dataSource) {
        if (analysisTraceService != null) {
            analysisTraceService.recordStep(stage, title, detail, dataSource);
        }
    }

    @Data
    public static class LookupResult {
        private QuestionNormalizerService.NormalizedQuestion normalizedQuestion;
        private List<QuestionMemoryRecord> candidates = List.of();
        private QuestionMemoryRecord hit;
        /** 问题 embed 向量，供下游语义检索复用，避免重复 embed */
        private List<Float> embedVector;

        public boolean hasHit() {
            return hit != null;
        }
    }
}
