package org.example.smartcustomer.client;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DashScopeClientTest {

    @Test
    void extractsContentFromSseDataLines() {
        List<String> chunks = DashScopeClient.extractChatStreamContents(
            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"思考\"}}]}\n\n" +
                "data: {\"choices\":[{\"delta\":{\"content\":\"余位\"}}]}\n\n" +
                "data: {\"choices\":[{\"delta\":{\"content\":\"原因\"}}]}\n\n" +
                "data: [DONE]\n\n"
        );

        assertEquals(List.of("余位", "原因"), chunks);
    }

    @Test
    void supportsSeparatedSystemAndUserMessages() throws Exception {
        assertEquals(String.class,
            DashScopeClient.class.getMethod("chat", String.class, String.class).getReturnType());
        assertEquals(Flux.class,
            DashScopeClient.class.getMethod("chatStream", String.class, String.class).getReturnType());
    }
}
