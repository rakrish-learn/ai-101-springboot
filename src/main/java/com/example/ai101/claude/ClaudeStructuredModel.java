package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.example.ai101.api.ModelOptions;
import com.example.ai101.extract.ExtractMode;
import com.example.ai101.extract.StructuredModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Structured output from Claude. Billed per call. In schema mode the schema goes in output_config.format, and
 * Anthropic enforces it while Claude writes.
 * <p>
 * Claude's structured outputs don't support some JSON Schema rules (minimum, maximum, minLength, maxLength,
 * ...). Those are removed from the copy sent to Claude, and the extraction loop still checks every rule of
 * the full schema afterwards. Anthropic's Python and TypeScript SDKs do the same.
 */
@Component
public class ClaudeStructuredModel implements StructuredModel {

    /** JSON Schema rules that Claude's structured outputs reject. */
    static final Set<String> UNSUPPORTED = Set.of("minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum",
            "multipleOf", "minLength", "maxLength", "minItems", "maxItems", "uniqueItems");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AnthropicClient client;
    private final String model;
    private final long maxTokens;

    public ClaudeStructuredModel(AnthropicClient client,
                                 @Value("${claude.model}") String model,
                                 @Value("${claude.max-tokens}") long maxTokens) {
        this.client = client;
        this.model = model;
        this.maxTokens = maxTokens;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public String reply(String system, List<Turn> turns, JsonNode schema, ExtractMode mode, ModelOptions options) {
        ClaudeChatService.rejectSamplingOptions(options);
        if (mode == ExtractMode.JSON) {
            throw new IllegalArgumentException("Claude has no 'json' mode (JSON of any shape). "
                    + "Use mode 'schema' (enforced by Anthropic) or 'prompt' (only asked for).");
        }

        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .system(system);
        for (Turn turn : turns) {
            if ("assistant".equals(turn.role())) params.addAssistantMessage(turn.text());
            else params.addUserMessage(turn.text());
        }
        if (mode == ExtractMode.SCHEMA) {
            JsonOutputFormat.Schema.Builder claudeSchema = JsonOutputFormat.Schema.builder();
            supportedSchema(schema).forEach((key, value) -> claudeSchema.putAdditionalProperty(key, JsonValue.from(value)));
            params.outputConfig(OutputConfig.builder()
                    .format(JsonOutputFormat.builder().schema(claudeSchema.build()).build())
                    .build());
        }

        MessageCreateParams request = params.build();
        ClaudeTrace.request(request, 0);
        long start = System.nanoTime();
        Message response = client.messages().create(request);
        ClaudeTrace.response(response, System.nanoTime() - start);
        if (response.stopReason().map(StopReason.REFUSAL::equals).orElse(false)) {
            throw new IllegalStateException("Claude declined to answer this request.");
        }
        return ClaudeReplies.text(response);
    }

    /** A copy of the schema without the rules Claude rejects. Property names are kept, even "minimum". */
    @SuppressWarnings("unchecked")
    static Map<String, Object> supportedSchema(JsonNode schema) {
        return (Map<String, Object>) strip(JSON.convertValue(schema, Object.class), false);
    }

    @SuppressWarnings("unchecked")
    private static Object strip(Object node, boolean isPropertyMap) {
        if (node instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            ((Map<String, Object>) map).forEach((key, value) -> {
                if (isPropertyMap || !UNSUPPORTED.contains(key)) {
                    // Under "properties" the keys are property names; their values are schemas again.
                    copy.put(key, strip(value, !isPropertyMap && "properties".equals(key)));
                }
            });
            return copy;
        }
        if (node instanceof List<?> list) {
            return list.stream().map(item -> strip(item, false)).toList();
        }
        return node;
    }
}
