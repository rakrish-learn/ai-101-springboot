package com.example.ai101.api;

import com.example.ai101.tools.ToolCall;

import java.util.List;

/** Request/response bodies shared by every chat endpoint. {@code model} says which model actually answered. */
public final class ChatApi {

    private ChatApi() {}

    public record ChatRequest(String message) {
        public String requireMessage() {
            if (message == null || message.isBlank()) {
                throw new IllegalArgumentException("'message' must not be empty");
            }
            return message;
        }
    }

    public record ChatResponse(String model, String reply) {}

    public record ToolChatResponse(String model, String reply, List<ToolCall> toolCalls) {}
}
