package com.example.ai101.tools;

import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.Tool;

import java.util.List;
import java.util.Map;

/**
 * A tool a model can ask the app to run. Every Spring bean implementing this interface is offered to every
 * provider automatically: add a new tool by adding a new {@code @Component}. The tool is described once
 * here; {@link #claudeDefinition()} and {@link #openAiDefinition()} turn that description into each
 * provider's format.
 */
public interface AgentTool {

    /** Tool name as the model sees it (snake_case, unique). */
    String name();

    /** What the tool does and when to use it. The model decides whether to call the tool from this text. */
    String description();

    /** JSON-schema "properties" map for the tool input. */
    Map<String, Object> properties();

    /** Runs the tool. Throw {@link IllegalArgumentException} for bad input; the message goes back to the model. */
    String execute(Map<String, Object> input);

    /**
     * The tool in Claude's format. Strict mode guarantees the input matches the schema,
     * so every property is required and no extra properties are allowed.
     */
    default Tool claudeDefinition() {
        return Tool.builder()
                .name(name())
                .description(description())
                .strict(true)
                .inputSchema(Tool.InputSchema.builder()
                        .properties(JsonValue.from(properties()))
                        .required(List.copyOf(properties().keySet()))
                        .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                        .build())
                .build();
    }

    /**
     * The tool in the OpenAI-compatible "function" format, used for every local model (Ollama's own API uses the
     * same shape).
     */
    default Map<String, Object> openAiDefinition() {
        return Map.of(
                "type", "function",
                "function", Map.of(
                        "name", name(),
                        "description", description(),
                        "parameters", Map.of(
                                "type", "object",
                                "properties", properties(),
                                "required", List.copyOf(properties().keySet()))));
    }
}
