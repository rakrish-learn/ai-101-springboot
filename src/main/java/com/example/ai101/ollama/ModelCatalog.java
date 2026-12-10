package com.example.ai101.ollama;

import com.example.ai101.ollama.ModelsApi.Catalog;
import com.example.ai101.ollama.ModelsApi.ModelInfo;
import com.example.ai101.ollama.OllamaClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The installed models and what each can do. Uses Ollama's own API: the OpenAI-compatible /v1/models only
 * gives names.
 */
@Service
public class ModelCatalog {

    private final OllamaClient ollama;
    private final ModelMemoryGuard guard;

    public ModelCatalog(OllamaClient ollama, ModelMemoryGuard guard) {
        this.ollama = ollama;
        this.guard = guard;
    }

    public Catalog catalog() {
        Map<String, ModelMemoryGuard.Loaded> loaded = guard.loaded().stream()
                .collect(Collectors.toMap(ModelMemoryGuard.Loaded::name, m -> m, (a, b) -> a));
        List<ModelInfo> models = new ArrayList<>();
        for (JsonNode tag : ollama.tags().path("models")) {
            String name = tag.path("name").asString("");
            models.add(describe(name, tag.path("size").asLong(), ollama.show(name), loaded.get(name)));
        }
        return new Catalog(ollama.model(), guard.maxLoaded(), models);
    }

    static ModelInfo describe(String name, long fileBytes, JsonNode show, ModelMemoryGuard.Loaded loaded) {
        JsonNode details = show.path("details");
        JsonNode info = show.path("model_info");
        String arch = info.path("general.architecture").asString("");
        List<String> capabilities = new ArrayList<>();
        show.path("capabilities").forEach(c -> capabilities.add(c.asString()));
        List<Object> thinkingValues = null;
        if (show.path("thinking").path("values").isArray()) {
            thinkingValues = new ArrayList<>();
            for (JsonNode v : show.path("thinking").path("values")) {
                thinkingValues.add(v.isBoolean() ? v.asBoolean() : v.asString());
            }
        }
        return new ModelInfo(name, details.path("family").asString(""), details.path("parameter_size").asString(""),
                info.path("general.parameter_count").asLong(), details.path("quantization_level").asString(""),
                Math.round(fileBytes / 1e7) / 100.0, info.path(arch + ".context_length").asLong(), capabilities,
                thinkingValues, license(show), capabilities.contains("completion"), loaded != null,
                loaded == null ? null : Math.round(loaded.memoryBytes() / 1e8) / 10.0);
    }

    /** The license's short name if the model states one, else the first line of its license text. */
    static String license(JsonNode show) {
        String name = show.path("model_info").path("general.license").asString("");
        if (!name.isBlank()) return name;
        String text = show.path("license").asString("").strip();
        if (text.isBlank()) return null;
        String first = text.lines().map(String::strip).filter(l -> !l.isBlank()).findFirst().orElse("");
        return first.length() > 80 ? first.substring(0, 80) + "..." : first;
    }
}
