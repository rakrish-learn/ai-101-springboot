package com.example.ai101.openaicompat;

import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ChatApi.ConversationView;
import com.example.ai101.conversation.ConversationNotFoundException;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.openaicompat.OpenAiCompatApi.LocalAnswer;
import com.example.ai101.openaicompat.OpenAiCompatApi.LocalChatResponse;
import com.example.ai101.openaicompat.OpenAiCompatApi.LocalToolChatResponse;
import com.example.ai101.trace.AiTrace;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Chat with the local models - the default. Any installed model, chosen per conversation with "model" (default
 * ollama.model); GET /api/models lists them. The /api/llama/... paths are the same endpoints under their
 * original names. Free per call.
 */
@RestController
@RequestMapping("/api")
public class LocalController {

    private final LocalChatService chat;
    private final ConversationStore<Map<String, Object>> conversations;

    public LocalController(LocalChatService chat, ConversationStore<Map<String, Object>> conversations) {
        this.chat = chat;
        this.conversations = conversations;
    }

    @PostMapping({"/chat", "/llama/chat"})
    public LocalChatResponse chat(@RequestBody ChatRequest request) {
        request.requireMessage();   // 400 before anything else
        LocalAnswer a = chat.ask(request, false);
        return new LocalChatResponse(a.model(), a.reply(), a.thinking(), a.usage(), round(a.seconds()), a.conversationId());
    }

    @PostMapping({"/tools/chat", "/llama/tools/chat"})
    public LocalToolChatResponse toolChat(@RequestBody ChatRequest request) {
        request.requireMessage();
        LocalAnswer a = chat.ask(request, true);
        return new LocalToolChatResponse(a.model(), a.reply(), a.thinking(), a.toolCalls(), a.usage(),
                round(a.seconds()), a.conversationId());
    }

    /** The stored history, exactly as it will be sent on the next turn (no thinking in it). Free: no model call. */
    @GetMapping("/llama/conversations/{id}")
    public ConversationView conversation(@PathVariable String id) {
        return conversations.find(id)
                .map(c -> new ConversationView(c.id(), c.endpoint(), c.model(), c.systemPrompt(), c.messages().size(),
                        c.lastUsed(), c.messages()))
                .orElseThrow(() -> new ConversationNotFoundException(id));
    }

    @DeleteMapping("/llama/conversations/{id}")
    public ResponseEntity<Void> deleteConversation(@PathVariable String id) {
        if (!conversations.delete(id)) throw new ConversationNotFoundException(id);
        return ResponseEntity.noContent().build();
    }

    /** Forgets all local conversations. Free: no model call. */
    @DeleteMapping("/llama/conversations")
    public Map<String, Integer> deleteAllConversations() {
        int deleted = conversations.deleteAll();
        AiTrace.log.info("deleted {} local conversation(s)", deleted);
        return Map.of("deleted", deleted);
    }

    private static double round(double seconds) {
        return Math.round(seconds * 10) / 10.0;
    }
}
