package com.example.ai101.extract;

import com.example.ai101.prompts.PromptTemplate;
import com.networknt.schema.Schema;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * One kind of extraction: a JSON Schema (the shape of the answer, and the rules its values must follow) and a
 * prompt template with {{text}}. Both are files in src/main/resources/extract/.
 */
public final class ExtractionTask {

    private final String name;
    private final PromptTemplate prompt;
    private final JsonNode schemaJson;
    private final Schema validator;

    ExtractionTask(String name, PromptTemplate prompt, JsonNode schemaJson, Schema validator) {
        this.name = name;
        this.prompt = prompt;
        this.schemaJson = schemaJson;
        this.validator = validator;
    }

    public String name() {
        return name;
    }

    public String description() {
        return prompt.description();
    }

    /** The full schema, with every rule. */
    public JsonNode schema() {
        return schemaJson;
    }

    /** The prompt with the given values filled in. Only the placeholders the template uses are passed on. */
    String prompt(Map<String, String> values) {
        Map<String, String> used = new java.util.HashMap<>(values);
        used.keySet().retainAll(prompt.placeholders());
        return prompt.fill(used);
    }

    boolean usesPlaceholder(String name) {
        return prompt.placeholders().contains(name);
    }

    /** Every rule the answer breaks, as "$.rating: must have a maximum value of 5". Empty means valid. */
    public List<String> validate(JsonNode answer) {
        return validator.validate(answer).stream()
                .map(e -> e.toString())
                .map(m -> m.startsWith(": ") ? "top level" + m : m)   // an error about the object as a whole
                .toList();
    }
}
