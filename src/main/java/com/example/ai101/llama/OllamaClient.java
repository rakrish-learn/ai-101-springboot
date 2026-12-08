package com.example.ai101.llama;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thin client for Ollama's native chat endpoint (POST /api/chat), used by both Llama services.
 * No SDK needed: Spring's RestClient plus Jackson.
 */
@Component
public class OllamaClient {

    /** Assistant message returned by Ollama. {@code tool_calls} is null or empty when the model answered directly. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OllamaMessage(String role, String content, List<OllamaToolCall> tool_calls) {

        /** As a request message, to send the model's own turn back in the history. */
        Map<String, Object> toRequest() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("role", role);
            m.put("content", content == null ? "" : content);
            if (tool_calls != null && !tool_calls.isEmpty()) {
                m.put("tool_calls", tool_calls);
            }
            return m;
        }

        boolean hasToolCalls() {
            return tool_calls != null && !tool_calls.isEmpty();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OllamaToolCall(OllamaFunction function) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OllamaFunction(String name, Map<String, Object> arguments) {}

    /** Ollama also returns timing and token-count fields; only the message is needed. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OllamaResponse(OllamaMessage message) {}

    private final RestClient http;
    private final String model;

    public OllamaClient(RestClient ollamaRestClient, @Value("${ollama.model}") String model) {
        this.http = ollamaRestClient;
        this.model = model;
    }

    public String model() {
        return model;
    }

    /** One non-streaming chat call. Pass an empty tools list for plain chat. */
    public OllamaMessage chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", messages);
        body.put("stream", false);
        if (!tools.isEmpty()) {
            body.put("tools", tools);
        }
        OllamaResponse response = http.post()
                .uri("/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(OllamaResponse.class);
        if (response == null || response.message() == null) {
            throw new IllegalStateException("Ollama returned an empty response.");
        }
        return response.message();
    }
}
