package com.example.ai101.openaicompat;

import com.example.ai101.tools.ToolCall;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/**
 * The OpenAI chat completions wire format (POST /v1/chat/completions), as far as this app uses it, plus the
 * The OpenAI-compatible wire format, and the local chat response bodies. Field names are the wire names, so Jackson maps them directly.
 */
public final class OpenAiCompatApi {

    private OpenAiCompatApi() {}

    // --- what the server sends back ---

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Completion(String model, List<Choice> choices, Usage usage) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Choice(Message message, String finish_reason) {}

    /**
     * An assistant message. {@code content} is the answer; {@code tool_calls} the tools it wants run. A thinking
     * model's reasoning comes in {@code reasoning} (Ollama) or {@code reasoning_content} (DeepSeek's API, and
     * others); it isn't part of the OpenAI standard.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Message(String role, String content, List<ToolCallRequest> tool_calls, String reasoning,
                          String reasoning_content) {

        public boolean hasToolCalls() {
            return tool_calls != null && !tool_calls.isEmpty();
        }

        /** The reasoning text, whichever field it came in; null if none. */
        public String thinking() {
            String t = reasoning != null && !reasoning.isBlank() ? reasoning : reasoning_content;
            return t == null || t.isBlank() ? null : t.strip();
        }
    }

    /** {@code arguments} is a JSON object written as a string: the app has to parse it. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ToolCallRequest(String id, String type, Function function) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Function(String name, String arguments) {}

    /** Token counts. {@code completion_tokens} includes any thinking tokens. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Usage(int prompt_tokens, int completion_tokens, int total_tokens) {}

    // --- what the local chat endpoints return ---

    /** Tokens for the whole turn: every model call of it added up. */
    public record TokenUsage(int promptTokens, int completionTokens) {
        public static final TokenUsage NONE = new TokenUsage(0, 0);

        public TokenUsage plus(Usage usage) {
            return usage == null ? this
                    : new TokenUsage(promptTokens + usage.prompt_tokens(), completionTokens + usage.completion_tokens());
        }
    }

    /**
     * @param thinking the model's reasoning, shown once and not kept in the conversation; null if it didn't think
     * @param seconds  the whole turn, including loading the model if it wasn't in memory
     */
    public record LocalChatResponse(String model, String reply, String thinking, TokenUsage usage, double seconds,
                                    String conversationId) {}

    public record LocalToolChatResponse(String model, String reply, String thinking, List<ToolCall> toolCalls,
                                        TokenUsage usage, double seconds, String conversationId) {}

    /** What the chat services return to the controller. */
    public record LocalAnswer(String model, String reply, String thinking, List<ToolCall> toolCalls, TokenUsage usage,
                              double seconds, String conversationId) {}

    static Map<String, Object> message(String role, String content) {
        return Map.of("role", role, "content", content);
    }
}
