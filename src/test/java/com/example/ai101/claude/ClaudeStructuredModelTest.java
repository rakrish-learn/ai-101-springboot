package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.services.blocking.MessageService;
import com.example.ai101.api.ModelOptions;
import com.example.ai101.extract.ExtractApi.ExtractRequest;
import com.example.ai101.extract.ExtractionTasks;
import com.example.ai101.extract.Extractor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** What Claude would be sent for structured output. The fake client records the request, then stops: no API call. */
class ClaudeStructuredModelTest {

    private final AnthropicClient client = mock(AnthropicClient.class);
    private final MessageService messages = mock(MessageService.class);
    private final ArgumentCaptor<MessageCreateParams> sent = ArgumentCaptor.forClass(MessageCreateParams.class);
    private final ExtractionTasks tasks = new ExtractionTasks();
    private final Extractor extractor = new Extractor(tasks, 3);
    private final ClaudeStructuredModel claude = new ClaudeStructuredModel(client, "claude-haiku-5-5", 2000);

    ClaudeStructuredModelTest() {
        when(client.messages()).thenReturn(messages);
        when(messages.create(sent.capture())).thenThrow(new RuntimeException("stopped by the test"));
    }

    @Test
    void schemaModeSendsTheSchemaWithoutTheRulesClaudeRejects() {
        assertThrows(RuntimeException.class,
                () -> extractor.extract(claude, "review", new ExtractRequest("Nice screen, gets hot.", "schema", null)));

        MessageCreateParams request = sent.getValue();
        String sentSchema = request.outputConfig().orElseThrow().format().orElseThrow().schema().toString();
        assertTrue(sentSchema.contains("enum") && sentSchema.contains("rating"), sentSchema);
        assertFalse(sentSchema.contains("maximum") || sentSchema.contains("maxLength"), sentSchema);
        // The prompt still describes the full schema, rules included: the model should know them.
        assertTrue(request.messages().get(0).toString().contains("maximum"));
        assertTrue(request.system().isPresent(), "the extraction system prompt is sent");
    }

    @Test
    void stripsRulesButKeepsPropertiesWithTheSameName() {
        var schema = tasks.get("review").schema();
        Map<String, Object> stripped = ClaudeStructuredModel.supportedSchema(schema);
        @SuppressWarnings("unchecked")
        var rating = (Map<String, Object>) ((Map<String, Object>) stripped.get("properties")).get("rating");
        assertEquals(Map.of("type", "integer", "description", rating.get("description")), rating);

        // A property that happens to be called "minimum" is data, not a rule, so it stays.
        var tricky = tools.jackson.databind.json.JsonMapper.builder().build().readTree("""
                {"type":"object","properties":{"minimum":{"type":"integer","minimum":0}}}""");
        @SuppressWarnings("unchecked")
        var props = (Map<String, Object>) ClaudeStructuredModel.supportedSchema(tricky).get("properties");
        assertEquals(Map.of("type", "integer"), props.get("minimum"));
    }

    @Test
    void promptModeSendsNoOutputConfig() {
        assertThrows(RuntimeException.class,
                () -> extractor.extract(claude, "review", new ExtractRequest("text", "prompt", null)));
        assertTrue(sent.getValue().outputConfig().isEmpty());
    }

    @Test
    void jsonModeAndSamplingOptionsAreRefusedBeforeAnyPaidCall() {
        assertThrows(IllegalArgumentException.class,
                () -> extractor.extract(claude, "review", new ExtractRequest("text", "json", null)));
        assertThrows(IllegalArgumentException.class,
                () -> extractor.extract(claude, "review", new ExtractRequest("text", null, new ModelOptions(0.0, null, null, null))));
        verifyNoInteractions(messages);
    }
}
