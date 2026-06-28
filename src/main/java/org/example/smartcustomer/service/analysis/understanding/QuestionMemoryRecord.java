package org.example.smartcustomer.service.analysis.understanding;

import lombok.Data;
import org.example.smartcustomer.service.analysis.QuestionRoute;

@Data
public class QuestionMemoryRecord {
    private String id;
    private String rawQuestion;
    private String normalizedQuestion;
    private QuestionRoute route;
    private String routeJson;
    private double similarity;
    private int hitCount;
    private long createdAt;
    private long lastHitAt;
    private long lastVerifiedAt;
    private String status = "active";
    private String driftMessage = "";
}
