package com.example.ai101.extract;

import com.example.ai101.api.ModelOptions;
import tools.jackson.databind.JsonNode;

import java.util.List;

/** Request and response bodies of the /extract endpoints. */
public final class ExtractApi {

    private ExtractApi() {}

    /**
     * @param text    the text to extract from
     * @param mode    "schema" (default), "json" or "prompt"
     * @param options sampling settings, local models only. Default for local models: temperature 0, because
     *                extraction should give the same facts every time.
     */
    public record ExtractRequest(String text, String mode, ModelOptions options) {
        public String requireText() {
            if (text == null || text.isBlank()) throw new IllegalArgumentException("'text' must not be empty");
            return text;
        }
    }

    /** One try: what the model replied, and what was wrong with it (empty = valid). */
    public record Attempt(String reply, List<String> errors) {}

    /** The validated data, plus every attempt, so you can see what failed and how the retry fixed it. */
    public record ExtractResponse(String task, String model, String mode, JsonNode data, List<Attempt> attempts) {}

    /** One task, as listed by GET /api/extract. */
    public record TaskView(String name, String description, JsonNode schema) {}
}
