package com.example.ai101.ollama;

import com.example.ai101.api.ModelOptions;
import com.example.ai101.trace.AiTrace;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thin client for Ollama's native chat endpoint (POST /api/chat), used by both Ollama chat services.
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

    /**
     * The reply plus Ollama's statistics, as its API docs define them: {@code prompt_eval_count} = "number of
     * tokens in the prompt", {@code prompt_eval_cached_count} = "number of prompt tokens read from the cache",
     * {@code eval_count} = "number of tokens in the response". Durations are in nanoseconds.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OllamaResponse(OllamaMessage message, Integer prompt_eval_count, Integer prompt_eval_cached_count,
                                 Integer eval_count, Long total_duration) {}

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    private final RestClient http;
    private final String model;

    public OllamaClient(RestClient ollamaRestClient, @Value("${ollama.model}") String model) {
        this.http = ollamaRestClient;
        this.model = model;
    }

    public String model() {
        return model;
    }

    /**
     * One non-streaming chat call.
     *
     * @param system   the system prompt; null or "" for none. Ollama takes it as the first message, with
     *                 role "system". It is added here for this call only, never stored in the history.
     * @param tools    empty for plain chat
     * @param options  sampling settings; null for the model's defaults
     */
    public OllamaMessage chat(String system, List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                              ModelOptions options) {
        return chat(system, messages, tools, options, null);
    }

    /**
     * The same, with a {@code format} for structured output: "json" (any JSON) or a JSON Schema (that shape).
     * null for normal text.
     */
    public OllamaMessage chat(String system, List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                              ModelOptions options, Object format) {
        List<Map<String, Object>> sent = new ArrayList<>();
        if (system != null && !system.isBlank()) {
            sent.add(Map.of("role", "system", "content", system));
        }
        sent.addAll(messages);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", sent);
        body.put("stream", false);
        if (!tools.isEmpty()) {
            body.put("tools", tools);
        }
        Map<String, Object> sampling = options == null ? Map.of() : options.toOllama();
        if (!sampling.isEmpty()) {
            body.put("options", sampling);
        }
        if (format != null) {
            body.put("format", format);
        }

        AiTrace.modelCall();
        AiTrace.log.info("→ ollama {}: {} message(s){}{}{}{}", model, messages.size(),
                sent.size() > messages.size() ? " + system prompt " + AiTrace.preview(system) : "",
                tools.isEmpty() ? "" : ", tools " + toolNames(tools),
                sampling.isEmpty() ? "" : ", options " + sampling,
                format == null ? "" : ", format " + (format instanceof String f ? f : "JSON Schema"));
        AiTrace.debugJson("ollama request JSON:", () -> JSON.writeValueAsString(body));

        long start = System.nanoTime();
        // Read the raw text first so it can be logged exactly as Ollama sent it, then parse it.
        String raw = http.post()
                .uri("/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
        long elapsed = System.nanoTime() - start;
        AiTrace.debugJson("ollama response JSON:", () -> JSON.writeValueAsString(JSON.readTree(raw)));

        OllamaResponse response = raw == null || raw.isBlank() ? null : JSON.readValue(raw, OllamaResponse.class);
        if (response == null || response.message() == null) {
            throw new IllegalStateException("Ollama returned an empty response.");
        }
        OllamaMessage message = response.message();
        AiTrace.log.info("← ollama: {} (tokens in {}{} / out {}, {})",
                message.hasToolCalls()
                        ? "tool call(s) " + message.tool_calls().stream()
                                .map(c -> c.function().name() + " " + c.function().arguments()).toList()
                        : "answer " + AiTrace.preview(message.content()),
                response.prompt_eval_count(),
                response.prompt_eval_cached_count() == null || response.prompt_eval_cached_count() == 0
                        ? "" : " (" + response.prompt_eval_cached_count() + " from cache)",
                response.eval_count(), AiTrace.seconds(elapsed));
        return message;
    }

    /**
     * Any Ollama endpoint, as raw JSON, logged like every other call. Used by the lab, which needs fields
     * the chat methods don't return (logprobs, token statistics, model details).
     */
    public JsonNode call(String path, Map<String, Object> body) {
        boolean runsModel = path.equals("/api/chat") || path.equals("/api/generate");
        if (runsModel) AiTrace.modelCall();
        AiTrace.log.info("→ ollama {} {}", path, model);
        AiTrace.debugJson("ollama request JSON:", () -> JSON.writeValueAsString(body));
        long start = System.nanoTime();
        String raw = http.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(String.class);
        long elapsed = System.nanoTime() - start;
        if (raw == null || raw.isBlank()) throw new IllegalStateException("Ollama returned an empty response.");
        JsonNode response = JSON.readTree(raw);
        AiTrace.debugJson("ollama response JSON:", () -> JSON.writeValueAsString(response));
        AiTrace.log.info("← ollama {}{}, {}", path, runsModel
                ? " (tokens in " + response.path("prompt_eval_count").asInt() + " / out " + response.path("eval_count").asInt() + ")"
                : "", AiTrace.seconds(elapsed));
        return response;
    }

    /**
     * How many tokens this model splits {@code text} into. Ollama has no tokenize endpoint, so this sends the
     * text as-is ("raw": no chat template), lets the model write just one token, and reads how many tokens it
     * read. Llama adds one hidden start-of-text token to every input; that one isn't counted.
     */
    public int countTokens(String text) {
        Map<String, Object> body = Map.of("model", model, "prompt", text, "raw", true, "stream", false,
                "options", Map.of("num_predict", 1));
        return Math.max(0, call("/api/generate", body).path("prompt_eval_count").asInt() - 1);
    }

    /** The model's details: parameters, quantization, context length, license, ... (Ollama's /api/show). */
    public JsonNode show() {
        return call("/api/show", Map.of("model", model));
    }

    /** The downloaded models with their file sizes (Ollama's /api/tags). */
    public JsonNode tags() {
        JsonNode tags = JSON.readTree(http.get().uri("/api/tags").retrieve().body(String.class));
        return tags == null ? JSON.createObjectNode() : tags;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> toolNames(List<Map<String, Object>> tools) {
        return tools.stream().map(t -> ((Map<String, Object>) t.get("function")).get("name")).toList();
    }
}
