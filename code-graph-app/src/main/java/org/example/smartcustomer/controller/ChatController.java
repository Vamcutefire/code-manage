package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.ChatRequest;
import org.example.smartcustomer.service.ChatService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    /**
     * 流式对话接口 (SSE)
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> chatStream(@RequestBody ChatRequest request) {
        return chatService.processMessageStream(request);
    }

    /**
     * 普通对话接口（非流式）
     */
    @PostMapping
    public String chat(@RequestBody ChatRequest request) {
        // 收集流式响应并返回完整内容
        StringBuilder result = new StringBuilder();
        chatService.processMessageStream(request)
            .collectList()
            .block();
        return "处理完成";
    }
}