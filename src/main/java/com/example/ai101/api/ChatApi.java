package com.example.ai101.api;

import com.example.ai101.tools.ToolCall;

import java.time.Instant;
import java.util.List;

/** Request/response bodies shared by every chat endpoint. {@code model} says which model actually answered. */
public final class ChatApi {

    private ChatApi() {}

    /**
     * @param conversationId optional. Leave it out to start a new conversation; send back the id from a
     *                       response to continue that conversation.
     * @param system         optional system prompt: who the model should be and how it should answer. Only
     *                       for a new conversation; a conversation keeps the one it started with. Leave it
     *                       out for the default (chat.system-prompt); send "" for no system prompt at all.
     * @param options        optional sampling settings, local models only.
     * @param model          optional, local endpoints only: which installed local model answers. A conversation
     *                       keeps the model it started with.
     * @param reasoningEffort optional, local endpoints only: "none", "low", "medium" or "high" - how much a
     *                       thinking model thinks first ("none" = off, where the model allows it).
     */
    public record ChatRequest(String message, String conversationId, String system, ModelOptions options,
                              String model, String reasoningEffort) {

        /** The fields every endpoint takes; no model choice. */
        public ChatRequest(String message, String conversationId, String system, ModelOptions options) {
            this(message, conversationId, system, options, null, null);
        }

        public static ChatRequest of(String message, String conversationId) {
            return new ChatRequest(message, conversationId, null, null);
        }

        /**
         * For endpoints with a fixed model: 'model' and 'reasoningEffort' would be ignored there, and a model
         * choice that is silently ignored is misleading, so they are rejected (400).
         */
        public void rejectModelChoice(String fixedModel) {
            if (model != null || reasoningEffort != null) {
                throw new IllegalArgumentException("'model' and 'reasoningEffort' can't be chosen here: this endpoint "
                        + "always uses " + fixedModel + ". The local endpoints (/api/chat, /api/tools/chat) take any installed "
                        + "model: GET /api/models lists them.");
            }
        }

        public String requireMessage() {
            if (message == null || message.isBlank()) {
                throw new IllegalArgumentException("'message' must not be empty");
            }
            return message;
        }
    }

    public record ChatResponse(String model, String reply, String conversationId) {}

    public record ToolChatResponse(String model, String reply, List<ToolCall> toolCalls, String conversationId) {}

    /**
     * A stored conversation, exactly as it will be sent to the model on the next turn. {@code model} is set
     * for local conversations, which keep the model they started with; null elsewhere (fixed model).
     */
    public record ConversationView(String conversationId, String endpoint, String model, String systemPrompt,
                                   int messageCount, Instant lastUsed, List<?> messages) {}
}
