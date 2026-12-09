package com.example.ai101.extract;

import java.util.Arrays;
import java.util.Locale;

/** How strongly the JSON shape is enforced. The prompt always describes the schema; only enforcement changes. */
public enum ExtractMode {

    /** Only asked for in the prompt. Nothing stops chatty text, missing fields or broken JSON. */
    PROMPT,
    /** JSON mode: the reply is guaranteed to be JSON, but of any shape (Ollama only). */
    JSON,
    /** The schema itself constrains generation, so the reply has the right shape. Values are still checked. */
    SCHEMA;

    /** null means the default, SCHEMA. */
    public static ExtractMode parse(String mode) {
        if (mode == null || mode.isBlank()) return SCHEMA;
        try {
            return valueOf(mode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("'mode' must be one of " + Arrays.stream(values())
                    .map(m -> m.name().toLowerCase(Locale.ROOT)).toList());
        }
    }

    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }
}
