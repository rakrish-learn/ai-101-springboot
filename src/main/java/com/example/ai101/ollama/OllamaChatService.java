package com.example.ai101.ollama;

import com.example.ai101.api.ChatAnswer;
import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.conversation.Conversation;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.trace.AiTrace;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Plain chat with a local model: the stored history plus the new question, one Ollama call, no tools. */
@Service
public class OllamaChatService {

    private final OllamaClient ollama;
    private final ConversationStore<Map<String, Object>> conversations;

    public OllamaChatService(OllamaClient ollama, ConversationStore<Map<String, Object>> conversations) {
        this.ollama = ollama;
        this.conversations = conversations;
    }

    /** One turn. No conversationId starts a new conversation. */
    public ChatAnswer ask(ChatRequest request) {
        String prompt = request.requireMessage();
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        Conversation<Map<String, Object>> conversation =
                conversations.startOrContinue(request.conversationId(), "chat", request.system());
        try {
            // Start from the stored history: this is the whole of the model's "memory".
            List<Map<String, Object>> messages = new ArrayList<>(conversation.messages());
            AiTrace.log.info("conversation {} ({} earlier message(s))", conversation.id(), messages.size());
            messages.add(Map.of("role", "user", "content", prompt));

            OllamaClient.OllamaMessage reply = ollama.chat(conversation.systemPrompt(), messages, List.of(), request.options());

            messages.add(reply.toRequest());
            conversations.save(conversation, messages);
            return new ChatAnswer(reply.content(), conversation.id());
        } finally {
            conversations.release(conversation);
        }
    }

    public String model() {
        return ollama.model();
    }
}
