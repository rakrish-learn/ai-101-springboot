package com.example.ai101.openaicompat;

import com.example.ai101.api.ModelOptions;
import com.example.ai101.extract.ExtractMode;
import com.example.ai101.extract.StructuredModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

/**
 * Structured output from a local model, through the standard {@code response_format} field: nothing (prompt mode),
 * {@code {"type": "json_object"}} (any valid JSON), or {@code {"type": "json_schema", ...}} with the JSON Schema
 * (that shape). Ollama turns the schema into rules that restrict which tokens the model may produce next.
 */
@Component
public class OpenAiCompatStructuredModel implements StructuredModel {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final OpenAiCompatClient client;
    private final String model;

    public OpenAiCompatStructuredModel(OpenAiCompatClient client, @Value("${ollama.model}") String model) {
        this.client = client;
        this.model = model;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public String reply(String system, List<Turn> turns, JsonNode schema, ExtractMode mode, ModelOptions options) {
        if (options != null && options.num_ctx() != null) {
            throw new IllegalArgumentException("'options.num_ctx' can't be set through the OpenAI-compatible API");
        }
        List<Map<String, Object>> messages = turns.stream()
                .map(t -> Map.<String, Object>of("role", t.role(), "content", t.text()))
                .toList();
        Map<String, Object> extra = switch (mode) {
            case PROMPT -> Map.of();
            case JSON -> Map.of("response_format", Map.of("type", "json_object"));
            case SCHEMA -> Map.of("response_format", Map.of("type", "json_schema",
                    "json_schema", Map.of("name", "answer", "strict", true, "schema", JSON.convertValue(schema, Map.class))));
        };
        // Extraction wants the same facts every time, not creativity: temperature 0 unless the request says otherwise.
        ModelOptions sampling = options != null ? options : ModelOptions.temperature(0);
        String content = client.chat(model, system, messages, List.of(), sampling, null, extra).message().content();
        return content == null ? "" : content;
    }
}
