package com.example.ai101.openaicompat;

import com.example.ai101.api.ModelOptions;
import com.example.ai101.ollama.ModelMemoryGuard;
import com.example.ai101.openaicompat.CompareApi.CompareRequest;
import com.example.ai101.openaicompat.CompareApi.CompareResponse;
import com.example.ai101.openaicompat.CompareApi.CompareResult;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The same prompt to up to {@code models.max-loaded} models, one after another, at temperature 0, through the
 * standard API. Each answer comes with its token counts and how long the call took.
 */
@Service
public class Comparer {

    private final OpenAiCompatClient client;
    private final ModelMemoryGuard guard;

    public Comparer(OpenAiCompatClient client, ModelMemoryGuard guard) {
        this.client = client;
        this.guard = guard;
    }

    public CompareResponse compare(CompareRequest request) {
        String prompt = request.prompt();
        if (prompt == null || prompt.isBlank()) throw new IllegalArgumentException("'prompt' must not be empty");
        List<String> models = request.models() == null ? List.of() : request.models();
        if (models.isEmpty() || models.size() > guard.maxLoaded() || models.stream().anyMatch(m -> m == null || m.isBlank())) {
            throw new IllegalArgumentException("'models': 1 to " + guard.maxLoaded() + " model names (models.max-loaded)");
        }
        int maxTokens = request.maxTokens() == null ? 1500 : request.maxTokens();
        if (maxTokens < 1 || maxTokens > 8000) throw new IllegalArgumentException("'maxTokens' must be 1 to 8000");
        String effort = request.reasoningEffort();
        if (effort != null && !OpenAiCompatClient.REASONING_EFFORTS.contains(effort)) {
            throw new IllegalArgumentException("'reasoningEffort' must be one of " + OpenAiCompatClient.REASONING_EFFORTS);
        }

        List<CompareResult> results = new ArrayList<>();
        for (String name : models) {
            String model = name.strip();
            try {
                boolean loaded = guard.loaded().stream().anyMatch(m -> m.name().equals(ModelMemoryGuard.withTag(model)));
                OpenAiCompatClient.Reply reply = client.chat(model, request.system(),
                        List.of(OpenAiCompatApi.message("user", prompt)), List.of(), ModelOptions.temperature(0),
                        effort, Map.of("max_tokens", maxTokens));
                OpenAiCompatApi.Message m = reply.message();
                results.add(new CompareResult(model, m.content() == null ? "" : m.content().strip(), m.thinking(),
                        reply.usage() == null ? null : reply.usage().prompt_tokens(),
                        reply.usage() == null ? null : reply.usage().completion_tokens(),
                        Math.round(reply.nanos() / 1e8) / 10.0, !loaded, null));
            } catch (IllegalArgumentException e) {
                // This model failed (e.g. not installed); the others still run. Ollama being down is not caught.
                results.add(CompareResult.failed(model, e.getMessage()));
            }
        }
        return new CompareResponse(prompt, results);
    }
}
