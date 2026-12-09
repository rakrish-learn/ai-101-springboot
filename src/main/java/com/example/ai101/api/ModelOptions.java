package com.example.ai101.api;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Sampling settings: how the model picks each next word. All optional; leave one out to use the model's
 * default. Local models only: current Claude models reject these settings (see the Claude services).
 *
 * @param temperature randomness, 0 to 2. 0 = always the most likely word (focused, repeatable),
 *                    higher = more varied and creative, and more likely to go wrong.
 * @param top_p       0 to 1. Only the most likely words whose probabilities add up to top_p are candidates;
 *                    0.9 cuts off the unlikely 10%. Usually change temperature or top_p, not both.
 * @param seed        fixes the random choices: same seed + same prompt + same settings = same answer.
 */
public record ModelOptions(Double temperature, Double top_p, Integer seed) {

    public ModelOptions {
        if (temperature != null && (temperature < 0 || temperature > 2)) {
            throw new IllegalArgumentException("'options.temperature' must be between 0 and 2");
        }
        if (top_p != null && (top_p <= 0 || top_p > 1)) {
            throw new IllegalArgumentException("'options.top_p' must be above 0 and at most 1");
        }
    }

    /** The settings that were given, in Ollama's "options" format. */
    public Map<String, Object> toOllama() {
        Map<String, Object> options = new LinkedHashMap<>();
        if (temperature != null) options.put("temperature", temperature);
        if (top_p != null) options.put("top_p", top_p);
        if (seed != null) options.put("seed", seed);
        return options;
    }
}
