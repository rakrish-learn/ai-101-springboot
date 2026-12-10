package com.example.ai101.claude;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.messages.MessageParam;
import com.example.ai101.api.ChatAnswer;
import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ChatApi.ChatResponse;
import com.example.ai101.api.ChatApi.ConversationView;
import com.example.ai101.api.ChatApi.ToolChatResponse;
import com.example.ai101.conversation.ConversationNotFoundException;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.api.ToolAnswer;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Claude API - only reached when the path names it explicitly. Every chat call is billed. */
@RestController
@RequestMapping("/api/claude")
public class ClaudeController {

    private final ClaudeChatService chat;
    private final ClaudeToolChatService toolChat;
    private final ConversationStore<MessageParam> conversations;
    private final String model;

    public ClaudeController(ClaudeChatService chat, ClaudeToolChatService toolChat,
                            ConversationStore<MessageParam> conversations, @Value("${claude.model}") String model) {
        this.chat = chat;
        this.toolChat = toolChat;
        this.conversations = conversations;
        this.model = model;
    }

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) {
        request.requireMessage();
        request.rejectModelChoice(model);   // before any paid call
        ChatAnswer answer = chat.ask(request);
        return new ChatResponse(model, answer.text(), answer.conversationId());
    }

    @PostMapping("/tools/chat")
    public ToolChatResponse toolChat(@RequestBody ChatRequest request) {
        request.requireMessage();
        request.rejectModelChoice(model);   // before any paid call
        ToolAnswer answer = toolChat.ask(request);
        return new ToolChatResponse(model, answer.text(), answer.toolCalls(), answer.conversationId());
    }

    /**
     * The stored history, exactly as it will be sent to Claude on the next turn. Free: reads local memory
     * only, no API call. Converted with the SDK's own JSON mapper so it shows Claude's wire format.
     */
    @GetMapping("/conversations/{id}")
    public ConversationView conversation(@PathVariable String id) {
        return conversations.find(id)
                .map(c -> new ConversationView(c.id(), c.endpoint(), c.model(), c.systemPrompt(), c.messages().size(), c.lastUsed(),
                        c.messages().stream().map(m -> ObjectMappers.jsonMapper().convertValue(m, Map.class)).toList()))
                .orElseThrow(() -> new ConversationNotFoundException(id));
    }

    @DeleteMapping("/conversations/{id}")
    public ResponseEntity<Void> deleteConversation(@PathVariable String id) {
        if (!conversations.delete(id)) throw new ConversationNotFoundException(id);
        return ResponseEntity.noContent().build();
    }

    /** Forgets all Claude conversations. Free: no model call. */
    @DeleteMapping("/conversations")
    public Map<String, Integer> deleteAllConversations() {
        int deleted = conversations.deleteAll();
        AiTrace.log.info("deleted {} Claude conversation(s)", deleted);
        return Map.of("deleted", deleted);
    }
}
