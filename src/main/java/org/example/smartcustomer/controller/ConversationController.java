package org.example.smartcustomer.controller;

import org.example.smartcustomer.dto.ApiResponse;
import org.example.smartcustomer.entity.Conversation;
import org.example.smartcustomer.entity.Message;
import org.example.smartcustomer.service.ConversationService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationService conversationService;

    public ConversationController(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    /**
     * 获取用户的所有会话
     */
    @GetMapping("/user/{userId}")
    public ApiResponse getUserConversations(@PathVariable String userId) {
        List<Conversation> conversations = conversationService.getUserConversations(userId);
        return ApiResponse.success("获取成功", conversations);
    }

    /**
     * 获取会话详情
     */
    @GetMapping("/{conversationId}")
    public ApiResponse getConversation(@PathVariable String conversationId) {
        Conversation conversation = conversationService.getConversation(conversationId);
        if (conversation == null) {
            return ApiResponse.error("会话不存在");
        }
        return ApiResponse.success("获取成功", conversation);
    }

    /**
     * 获取会话的所有消息
     */
    @GetMapping("/{conversationId}/messages")
    public ApiResponse getConversationMessages(@PathVariable String conversationId) {
        List<Message> messages = conversationService.getConversationMessages(conversationId);
        return ApiResponse.success("获取成功", messages);
    }

    /**
     * 创建新会话
     */
    @PostMapping
    public ApiResponse createConversation(@RequestParam String userId,
                                            @RequestParam(required = false) String jiraId,
                                            @RequestParam(required = false) String title) {
        Conversation conversation = conversationService.createConversation(userId, jiraId, title);
        return ApiResponse.success("创建成功", conversation);
    }

    /**
     * 根据Jira ID查找会话
     */
    @GetMapping("/jira/{jiraId}")
    public ApiResponse findByJiraId(@PathVariable String jiraId) {
        Conversation conversation = conversationService.findByJiraId(jiraId);
        if (conversation == null) {
            return ApiResponse.error("会话不存在");
        }
        return ApiResponse.success("获取成功", conversation);
    }
}