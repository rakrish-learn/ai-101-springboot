package com.example.ai101.openaicompat;

import com.example.ai101.api.ModelOptions;
import com.example.ai101.ollama.ModelMemoryGuard;
import com.example.ai101.openaicompat.OpenAiCompatApi.Completion;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Client for the OpenAI-compatible chat API (POST /v1/chat/completions): the format most model servers and
 * providers accept. "OpenAI-compatible" is about the format, not the destination: it points at Ollama on this
 * machine ({@code openaicompat.base-url}). Pointing it elsewhere (and setting {@code openaicompat.api-key}) would
 * reach another server or a hosted provider with the same code.
 * <p>
 * Every text-generating feature of the app uses this client: chat, tools, prompt templates, structured output
 * and the model comparison. Only hosting and inspecting models (ollama/) uses Ollama's own API.
 */
@Component
public class OpenAiCompatClient {

    /** What a call returns: the message, its token counts, and how long it took. */
    public record Reply(OpenAiCompatApi.Message message, OpenAiCompatApi.Usage usage, long nanos) {}

    public static final Set<String> REASONING_EFFORTS = Set.of("none", "low", "medium", "high");

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    private final RestClient http;
    private final ModelMemoryGuard guard;

    @Autowired
    public OpenAiCompatClient(RestClient openAiCompatRestClient, ModelMemoryGuard guard) {
        this.http = openAiCompatRestClient;
        this.guard = guard;
    }

    /** Without the loaded-models limit (tests). */
    public OpenAiCompatClient(RestClient openAiCompatRestClient) {
        this(openAiCompatRestClient, null);
    }

    /**
     * One non-streaming call.
     *
     * @param system          null or "" for none; sent as the first message, role "system"
     * @param tools           empty for plain chat
     * @param options         temperature, top_p, seed (num_ctx isn't part of this API: rejected earlier)
     * @param reasoningEffort null for the model's default
     */
    public Reply chat(String model, String system, List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                      ModelOptions options, String reasoningEffort) {
        return chat(model, system, messages, tools, options, reasoningEffort, Map.of());
    }

    /**
     * The same, with extra request fields, e.g. {@code response_format} (structured output) or {@code max_tokens}.
     */
    public Reply chat(String model, String system, List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                      ModelOptions options, String reasoningEffort, Map<String, Object> extra) {
        List<Map<String, Object>> sent = new ArrayList<>();
        if (system != null && !system.isBlank()) sent.add(OpenAiCompatApi.message("system", system));
        sent.addAll(messages);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", sent);
        if (!tools.isEmpty()) body.put("tools", tools);
        if (options != null) {
            if (options.temperature() != null) body.put("temperature", options.temperature());
            if (options.top_p() != null) body.put("top_p", options.top_p());
            if (options.seed() != null) body.put("seed", options.seed());
        }
        if (reasoningEffort != null) body.put("reasoning_effort", reasoningEffort);
        body.putAll(extra);

        if (guard != null) guard.beforeCall(model);
        AiTrace.modelCall();
        AiTrace.log.info("→ openai-compatible {}: {} message(s){}{}{}{}", model, messages.size(),
                sent.size() > messages.size() ? " + system prompt " + AiTrace.preview(system) : "",
                tools.isEmpty() ? "" : ", " + tools.size() + " tool(s)",
                reasoningEffort == null ? "" : ", reasoning_effort " + reasoningEffort,
                extra.containsKey("response_format") ? ", response_format " + responseFormatType(extra) : "");
        AiTrace.debugJson("openai-compatible request JSON:", () -> JSON.writeValueAsString(body));

        long start = System.nanoTime();
        String raw;
        try {
            raw = http.post().uri("/chat/completions").contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(String.class);
        } catch (HttpClientErrorException e) {
            throw clientError(model, e);
        }
        long elapsed = System.nanoTime() - start;
        AiTrace.debugJson("openai-compatible response JSON:", () -> JSON.writeValueAsString(JSON.readTree(raw)));

        Completion completion = raw == null || raw.isBlank() ? null : JSON.readValue(raw, Completion.class);
        if (completion == null || completion.choices() == null || completion.choices().isEmpty()
                || completion.choices().getFirst().message() == null) {
            throw new IllegalStateException("The model server returned an empty response.");
        }
        OpenAiCompatApi.Message message = completion.choices().getFirst().message();
        OpenAiCompatApi.Usage usage = completion.usage();
        AiTrace.log.info("← openai-compatible {}: {}{} (tokens in {} / out {}, {})", model,
                message.hasToolCalls()
                        ? "tool call(s) " + message.tool_calls().stream()
                                .map(c -> c.function().name() + " " + c.function().arguments()).toList()
                        : "answer " + AiTrace.preview(message.content()),
                message.thinking() == null ? "" : ", after thinking " + AiTrace.preview(message.thinking()),
                usage == null ? "?" : usage.prompt_tokens(), usage == null ? "?" : usage.completion_tokens(),
                AiTrace.seconds(elapsed));
        return new Reply(message, usage, elapsed);
    }

    /** What an embeddings call returns: one vector per input, in input order. */
    public record Embeddings(List<float[]> vectors, Integer promptTokens, long nanos) {}

    /**
     * POST /v1/embeddings: one vector per text. An embedding model turns text into a list of numbers, so that texts
     * with similar meaning get vectors that point in similar directions.
     */
    public Embeddings embed(String model, List<String> texts) {
        if (guard != null) guard.beforeCall(model);
        AiTrace.modelCall();
        AiTrace.log.info("→ openai-compatible {}: embeddings for {} text(s)", model, texts.size());
        long start = System.nanoTime();
        String raw;
        try {
            raw = http.post().uri("/embeddings").contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("model", model, "input", texts)).retrieve().body(String.class);
        } catch (HttpClientErrorException e) {
            throw clientError(model, e);
        }
        long elapsed = System.nanoTime() - start;
        JsonNode root = raw == null || raw.isBlank() ? null : JSON.readTree(raw);
        if (root == null || root.path("data").size() != texts.size()) {
            throw new IllegalStateException("The model server returned " + (root == null ? "no" : root.path("data").size())
                    + " embedding(s) for " + texts.size() + " text(s).");
        }
        float[][] ordered = new float[texts.size()][];
        int position = 0;
        for (JsonNode item : root.path("data")) {
            int index = item.has("index") ? item.path("index").asInt() : position;
            JsonNode numbers = item.path("embedding");
            float[] vector = new float[numbers.size()];
            for (int i = 0; i < vector.length; i++) vector[i] = (float) numbers.get(i).asDouble();
            ordered[index] = vector;
            position++;
        }
        Integer tokens = root.path("usage").has("prompt_tokens") ? root.path("usage").path("prompt_tokens").asInt() : null;
        AiTrace.log.info("← openai-compatible {}: {} vector(s) of {} numbers (tokens in {}, {})", model, ordered.length,
                ordered[0].length, tokens == null ? "?" : tokens, AiTrace.seconds(elapsed));
        return new Embeddings(List.of(ordered), tokens, elapsed);
    }

    @SuppressWarnings("unchecked")
    private static Object responseFormatType(Map<String, Object> extra) {
        return extra.get("response_format") instanceof Map<?, ?> f ? ((Map<String, Object>) f).get("type") : "?";
    }

    /** 4xx from the server: the request was wrong (unknown model, no tool support, ...) - a 400 for our caller. */
    private static IllegalArgumentException clientError(String model, HttpClientErrorException e) {
        String detail = e.getResponseBodyAsString();
        try {
            JsonNode error = JSON.readTree(detail).path("error");
            detail = error.isString() ? error.asString() : error.path("message").asString(detail);
        } catch (RuntimeException ignored) {
            // not JSON: keep the raw text
        }
        if (e.getStatusCode().value() == 404) {
            return new IllegalArgumentException("Model '" + model + "' isn't installed: run `ollama pull " + model
                    + "`, or pick one from GET /api/models. (" + detail + ")");
        }
        return new IllegalArgumentException("The model server rejected the request for '" + model + "': " + detail);
    }
}
