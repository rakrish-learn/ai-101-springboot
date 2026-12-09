package com.example.ai101.ollama;

import com.example.ai101.api.ChatAnswer;
import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ChatApi.ChatResponse;
import com.example.ai101.api.ChatApi.ConversationView;
import com.example.ai101.api.ChatApi.ToolChatResponse;
import com.example.ai101.conversation.ConversationNotFoundException;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.api.ToolAnswer;
import com.example.ai101.trace.AiTrace;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Local models through Ollama - the default. Paths without a model name also land here. Free per call. */
@RestController
@RequestMapping("/api")
public class OllamaController {

    private final OllamaChatService chat;
    private final OllamaToolChatService toolChat;
    private final ConversationStore<Map<String, Object>> conversations;

    public OllamaController(OllamaChatService chat, OllamaToolChatService toolChat,
                           ConversationStore<Map<String, Object>> conversations) {
        this.chat = chat;
        this.toolChat = toolChat;
        this.conversations = conversations;
    }

    @PostMapping({"/llama/chat", "/chat"})
    public ChatResponse chat(@RequestBody ChatRequest request) {
        ChatAnswer answer = chat.ask(request.requireMessage(), request.conversationId());
        return new ChatResponse(chat.model(), answer.text(), answer.conversationId());
    }

    @PostMapping({"/llama/tools/chat", "/tools/chat"})
    public ToolChatResponse toolChat(@RequestBody ChatRequest request) {
        ToolAnswer answer = toolChat.ask(request.requireMessage(), request.conversationId());
        return new ToolChatResponse(toolChat.model(), answer.text(), answer.toolCalls(), answer.conversationId());
    }

    /** The stored history, exactly as it will be sent to the model on the next turn. Free: no model call. */
    @GetMapping("/llama/conversations/{id}")
    public ConversationView conversation(@PathVariable String id) {
        return conversations.find(id)
                .map(c -> new ConversationView(c.id(), c.endpoint(), c.messages().size(), c.lastUsed(), c.messages()))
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
}
