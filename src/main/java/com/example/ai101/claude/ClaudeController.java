package com.example.ai101.claude;

import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ChatApi.ChatResponse;
import com.example.ai101.api.ChatApi.ToolChatResponse;
import com.example.ai101.tools.ToolAnswer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

/** Claude API - only reached when the path names it explicitly. Every call is billed. */
@RestController
@RequestMapping("/api/claude")
public class ClaudeController {

    private final ClaudeChatService chat;
    private final ClaudeToolChatService toolChat;
    private final String model;

    public ClaudeController(ClaudeChatService chat, ClaudeToolChatService toolChat, @Value("${claude.model}") String model) {
        this.chat = chat;
        this.toolChat = toolChat;
        this.model = model;
    }

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) {
        return new ChatResponse(model, chat.ask(request.requireMessage()));
    }

    @PostMapping("/tools/chat")
    public ToolChatResponse toolChat(@RequestBody ChatRequest request) {
        ToolAnswer answer = toolChat.ask(request.requireMessage());
        return new ToolChatResponse(model, answer.text(), answer.toolCalls());
    }
}
