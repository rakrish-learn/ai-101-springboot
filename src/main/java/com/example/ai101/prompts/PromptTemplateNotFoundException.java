package com.example.ai101.prompts;

import java.util.Set;

/** No template with that name. Returned as 404. */
public class PromptTemplateNotFoundException extends RuntimeException {
    public PromptTemplateNotFoundException(String name, Set<String> known) {
        super("No prompt template '" + name + "'. Templates: " + known);
    }
}
