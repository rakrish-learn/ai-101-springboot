package com.example.ai101.extract;

import com.example.ai101.api.ModelOptions;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * A model that can be asked for JSON. One implementation per provider, so the extraction loop
 * ({@link Extractor}) is written once.
 */
public interface StructuredModel {

    /** One message of the exchange, provider-neutral: role "user" or "assistant". */
    record Turn(String role, String text) {}

    String model();

    /**
     * One model call; returns the reply text.
     *
     * @param turns   starts and ends with a "user" turn
     * @param schema  the full JSON Schema; the provider decides how to enforce it for {@code mode}
     * @throws IllegalArgumentException the provider doesn't support {@code mode} or {@code options} (400)
     */
    String reply(String system, List<Turn> turns, JsonNode schema, ExtractMode mode, ModelOptions options);
}
