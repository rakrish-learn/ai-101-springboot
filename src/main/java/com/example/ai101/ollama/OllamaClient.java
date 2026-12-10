package com.example.ai101.ollama;

import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/**
 * Client for Ollama's own API, for what the OpenAI-compatible standard doesn't cover: model details
 * (/api/show, /api/tags) and the lab's look inside a model (raw token counts, logprobs, num_ctx, timings).
 * Generating text goes through openaicompat/ instead. No SDK needed: Spring's RestClient plus Jackson.
 * Before any call that runs a model, the {@link ModelMemoryGuard} makes sure it fits within the
 * loaded-models limit.
 */
@Component
public class OllamaClient {

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    private final RestClient http;
    private final String model;
    private final ModelMemoryGuard guard;

    @Autowired
    public OllamaClient(RestClient ollamaRestClient, @Value("${ollama.model}") String model, ModelMemoryGuard guard) {
        this.http = ollamaRestClient;
        this.model = model;
        this.guard = guard;
    }

    /** Without the loaded-models limit (tests). */
    public OllamaClient(RestClient ollamaRestClient, String model) {
        this(ollamaRestClient, model, null);
    }

    public String model() {
        return model;
    }

    /**
     * Any Ollama endpoint, as raw JSON, logged like every other call. Used by the lab, which needs fields
     * the chat methods don't return (logprobs, token statistics, model details).
     */
    public JsonNode call(String path, Map<String, Object> body) {
        boolean runsModel = path.equals("/api/chat") || path.equals("/api/generate");
        Object called = body.getOrDefault("model", model);
        if (runsModel && guard != null) guard.beforeCall(String.valueOf(called));
        if (runsModel) AiTrace.modelCall();
        AiTrace.log.info("→ ollama {} {}", path, called);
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
        return countTokens(model, text);
    }

    /** The same, with a chosen model: each model family has its own tokenizer. */
    public int countTokens(String model, String text) {
        Map<String, Object> body = Map.of("model", model, "prompt", text, "raw", true, "stream", false,
                "options", Map.of("num_predict", 1));
        return Math.max(0, call("/api/generate", body).path("prompt_eval_count").asInt() - 1);
    }

    /** The model's details: parameters, quantization, context length, license, ... (Ollama's /api/show). */
    public JsonNode show() {
        return show(model);
    }

    public JsonNode show(String model) {
        return call("/api/show", Map.of("model", model));
    }

    /** The downloaded models with their file sizes (Ollama's /api/tags). */
    public JsonNode tags() {
        JsonNode tags = JSON.readTree(http.get().uri("/api/tags").retrieve().body(String.class));
        return tags == null ? JSON.createObjectNode() : tags;
    }

}
