package com.example.ai101.llama;

import com.example.ai101.api.ChatAnswer;
import com.example.ai101.conversation.Conversation;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.trace.AiTrace;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Plain chat with a local model: the stored history plus the new question, one Ollama call, no tools. */
@Service
public class LlamaChatService {

    private final OllamaClient ollama;
    private final ConversationStore<Map<String, Object>> conversations;

    public LlamaChatService(OllamaClient ollama, ConversationStore<Map<String, Object>> conversations) {
        this.ollama = ollama;
        this.conversations = conversations;
    }

    /** One turn. {@code conversationId} null starts a new conversation. */
    public ChatAnswer ask(String prompt, String conversationId) {
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        Conversation<Map<String, Object>> conversation = conversations.startOrContinue(conversationId, "chat");
        try {
            // Start from the stored history: this is the whole of the model's "memory".
            List<Map<String, Object>> messages = new ArrayList<>(conversation.messages());
            AiTrace.log.info("conversation {} ({} earlier message(s))", conversation.id(), messages.size());
            messages.add(Map.of("role", "user", "content", prompt));

            OllamaClient.OllamaMessage reply = ollama.chat(messages, List.of());

            messages.add(reply.toRequest());
            saveAndLog(conversations, conversation, messages);
            return new ChatAnswer(reply.content(), conversation.id());
        } finally {
            conversations.release(conversation);
        }
    }

    public String model() {
        return ollama.model();
    }

    static <M> void saveAndLog(ConversationStore<M> store, Conversation<M> conversation, List<M> messages) {
        int dropped = store.save(conversation, messages);
        if (dropped > 0) {
            AiTrace.log.info("conversation {}: dropped {} oldest message(s) to stay within conversation.max-messages",
                    conversation.id(), dropped);
        }
    }
}
