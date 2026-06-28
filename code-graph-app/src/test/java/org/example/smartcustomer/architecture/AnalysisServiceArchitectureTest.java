package org.example.smartcustomer.architecture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalysisServiceArchitectureTest {

    @Test
    void analysisConversationHasSeparatedMajorServices() {
        assertServiceExists("src/main/java/org/example/smartcustomer/service/analysis/intent/QuestionIntentService.java");
        assertServiceExists("src/main/java/org/example/smartcustomer/service/analysis/intent/BusinessScopeResolver.java");
        assertServiceExists("src/main/java/org/example/smartcustomer/service/analysis/intent/EntityTargetResolver.java");
        assertServiceExists("src/main/java/org/example/smartcustomer/service/analysis/routing/AnalysisTaskRouter.java");
        assertServiceExists("src/main/java/org/example/smartcustomer/service/analysis/entrypoint/EndpointInventoryService.java");
        assertServiceExists("src/main/java/org/example/smartcustomer/service/analysis/code/CodeMatchService.java");
        assertServiceExists("src/main/java/org/example/smartcustomer/service/analysis/dialog/AnalysisEventLogService.java");
    }

    @Test
    void newAnalysisServicesDeclareResponsibilities() throws IOException {
        assertServiceCommentMentionsResponsibility("src/main/java/org/example/smartcustomer/service/analysis/intent/QuestionIntentService.java");
        assertServiceCommentMentionsResponsibility("src/main/java/org/example/smartcustomer/service/analysis/routing/AnalysisTaskRouter.java");
        assertServiceCommentMentionsResponsibility("src/main/java/org/example/smartcustomer/service/analysis/entrypoint/EndpointInventoryService.java");
        assertServiceCommentMentionsResponsibility("src/main/java/org/example/smartcustomer/service/analysis/dialog/AnalysisEventLogService.java");
    }

    private void assertServiceExists(String file) {
        assertTrue(Files.exists(Path.of(file)), "Missing analysis service: " + file);
    }

    private void assertServiceCommentMentionsResponsibility(String file) throws IOException {
        String source = Files.readString(Path.of(file));
        assertTrue(source.contains("负责："), file + " should document responsibilities");
        assertTrue(source.contains("不负责："), file + " should document boundaries");
    }
}
