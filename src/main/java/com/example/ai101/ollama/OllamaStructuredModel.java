package com.example.ai101.ollama;

import com.example.ai101.api.ModelOptions;
import com.example.ai101.extract.ExtractMode;
import com.example.ai101.extract.StructuredModel;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

/**
 * Structured output from a local model. Ollama's "format" field sets the enforcement: nothing (prompt mode),
 * "json" (any valid JSON), or the JSON Schema itself (that shape), which Ollama turns into rules that
 * restrict which tokens the model may produce next.
 */
@Component
public class OllamaStructuredModel implements StructuredModel {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final OllamaClient ollama;

    public OllamaStructuredModel(OllamaClient ollama) {
        this.ollama = ollama;
    }

    @Override
    public String model() {
        return ollama.model();
    }

    @Override
    public String reply(String system, List<Turn> turns, JsonNode schema, ExtractMode mode, ModelOptions options) {
        List<Map<String, Object>> messages = turns.stream()
                .map(t -> Map.<String, Object>of("role", t.role(), "content", t.text()))
                .toList();
        Object format = switch (mode) {
            case PROMPT -> null;
            case JSON -> "json";
            case SCHEMA -> JSON.convertValue(schema, Map.class);
        };
        // Extraction wants the same facts every time, not creativity: temperature 0 unless the request says otherwise.
        ModelOptions sampling = options != null ? options : new ModelOptions(0.0, null, null, null);
        return ollama.chat(system, messages, List.of(), sampling, format).content();
    }
}
