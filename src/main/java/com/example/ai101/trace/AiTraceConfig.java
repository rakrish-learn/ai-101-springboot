package com.example.ai101.trace;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Applies the {@code ai.trace.*} settings from application.properties to {@link AiTrace} at startup. */
@Component
public class AiTraceConfig {

    public AiTraceConfig(@Value("${ai.trace.max-json-chars:0}") int maxJsonChars) {
        AiTrace.setMaxJsonChars(maxJsonChars);
    }
}
