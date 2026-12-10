package com.example.ai101.ollama;

import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Keeps at most {@code models.max-loaded} models in memory. A loaded model takes its file size plus room for
 * its context (llama3.1:8b: 9.2 GB), and Ollama keeps each one for 5 minutes after its last use. Before a call
 * to a model that isn't loaded, this unloads the least recently used ones to make room.
 * <p>
 * Ollama can't tell who loaded a model, so one loaded outside the app (e.g. {@code ollama run}) counts too.
 */
@Component
public class ModelMemoryGuard {

    /** A model in memory now, from Ollama's /api/ps. {@code expiresAt} is when Ollama would unload it. */
    public record Loaded(String name, long memoryBytes, String expiresAt) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient http;
    private final int maxLoaded;

    public ModelMemoryGuard(RestClient ollamaRestClient, @Value("${models.max-loaded:2}") int maxLoaded) {
        if (maxLoaded < 1) throw new IllegalArgumentException("models.max-loaded must be at least 1");
        this.http = ollamaRestClient;
        this.maxLoaded = maxLoaded;
    }

    public int maxLoaded() {
        return maxLoaded;
    }

    /** Call before a request that runs {@code model}: makes room for it if needed. */
    public synchronized void beforeCall(String model) {
        String wanted = withTag(model);
        List<Loaded> loaded = new ArrayList<>(loaded());
        if (loaded.stream().anyMatch(m -> m.name().equals(wanted))) return;
        if (loaded.size() < maxLoaded) return;
        // Don't unload anything for a model that isn't installed: the call will fail anyway (400 with the fix).
        if (!installed().contains(wanted)) return;
        // Least recently used first: every model gets the same keep-alive, so the one expiring first was used last longest ago.
        loaded.sort(Comparator.comparing(Loaded::expiresAt));
        while (loaded.size() >= maxLoaded) {
            Loaded oldest = loaded.removeFirst();
            AiTrace.log.info("unloading {} ({} GB) to stay within {} loaded model(s), before loading {}",
                    oldest.name(), String.format("%.1f", oldest.memoryBytes() / 1e9), maxLoaded, wanted);
            unload(oldest.name());
        }
    }

    /** The models in memory now. */
    public List<Loaded> loaded() {
        String raw = http.get().uri("/api/ps").retrieve().body(String.class);
        List<Loaded> loaded = new ArrayList<>();
        if (raw == null || raw.isBlank()) return loaded;
        for (JsonNode m : JSON.readTree(raw).path("models")) {
            loaded.add(new Loaded(m.path("name").asString(""), m.path("size").asLong(), m.path("expires_at").asString("")));
        }
        return loaded;
    }

    /** The installed models' names, from /api/tags. */
    private List<String> installed() {
        String raw = http.get().uri("/api/tags").retrieve().body(String.class);
        List<String> names = new ArrayList<>();
        if (raw == null || raw.isBlank()) return names;
        for (JsonNode m : JSON.readTree(raw).path("models")) names.add(m.path("name").asString(""));
        return names;
    }

    /** Ollama's documented way to unload a model now: a request with keep_alive 0. */
    private void unload(String model) {
        http.post().uri("/api/generate").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("model", model, "keep_alive", 0)).retrieve().toBodilessEntity();
    }

    /** "gemma4" and "gemma4:latest" are the same model; Ollama lists the full name. */
    public static String withTag(String model) {
        return model.contains(":") ? model : model + ":latest";
    }
}
