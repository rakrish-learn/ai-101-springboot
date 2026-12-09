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
     */
    public record ChatRequest(String message, String conversationId, String system, ModelOptions options) {

        public static ChatRequest of(String message, String conversationId) {
            return new ChatRequest(message, conversationId, null, null);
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

    /** A stored conversation, exactly as it will be sent to the model on the next turn. */
    public record ConversationView(String conversationId, String endpoint, String systemPrompt, int messageCount,
                                   Instant lastUsed, List<?> messages) {}
}
