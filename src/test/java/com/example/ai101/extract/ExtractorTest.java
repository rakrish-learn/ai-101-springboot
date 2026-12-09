package com.example.ai101.extract;

import com.example.ai101.api.ModelOptions;
import com.example.ai101.extract.ExtractApi.ExtractRequest;
import com.example.ai101.extract.ExtractApi.ExtractResponse;
import com.example.ai101.extract.StructuredModel.Turn;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The validate-and-retry loop, with a scripted fake model. */
class ExtractorTest {

    private static final String VALID = """
            {"sentiment":"mixed","rating":3,"pros":["screen"],"cons":["heat"],"summary":"Nice but hot."}""";

    /** Replies with the scripted answers in order, and records every call. */
    static class ScriptedModel implements StructuredModel {
        final Deque<String> replies;
        final List<List<Turn>> calls = new ArrayList<>();
        ExtractMode lastMode;

        ScriptedModel(String... replies) {
            this.replies = new ArrayDeque<>(List.of(replies));
        }

        @Override public String model() { return "fake"; }

        @Override
        public String reply(String system, List<Turn> turns, JsonNode schema, ExtractMode mode, ModelOptions options) {
            calls.add(List.copyOf(turns));
            lastMode = mode;
            return replies.removeFirst();
        }
    }

    private final Clock wednesday = Clock.fixed(Instant.parse("2026-12-09T12:00:00Z"), ZoneOffset.UTC);
    private final Extractor extractor = new Extractor(new ExtractionTasks(), 3, wednesday);

    @Test
    void aValidFirstAnswerNeedsOneCall() {
        var model = new ScriptedModel(VALID);
        ExtractResponse r = extractor.extract(model, "review", new ExtractRequest("Nice screen, gets hot.", null, null));

        assertEquals(3, r.data().get("rating").asInt());
        assertEquals("schema", r.mode());
        assertEquals(ExtractMode.SCHEMA, model.lastMode);
        assertEquals(1, r.attempts().size());
        // The prompt holds the review and the schema.
        String prompt = model.calls.get(0).get(0).text();
        assertTrue(prompt.contains("Nice screen, gets hot.") && prompt.contains("\"rating\""));
    }

    @Test
    void invalidAnswersAreSentBackWithTheErrorsUntilOneIsValid() {
        var model = new ScriptedModel(
                "Sure! Here is the analysis you asked for.",                                   // not JSON
                VALID.replace("\"rating\":3", "\"rating\":7"),                                // breaks a rule
                "```json\n" + VALID + "\n```");                                               // valid, in a code block
        ExtractResponse r = extractor.extract(model, "review", new ExtractRequest("Nice screen, gets hot.", "prompt", null));

        assertEquals(3, r.attempts().size());
        assertTrue(r.attempts().get(0).errors().get(0).startsWith("The reply is not valid JSON"));
        assertEquals(List.of("/rating: must have a maximum value of 5"), r.attempts().get(1).errors());
        assertEquals(List.of(), r.attempts().get(2).errors());

        // The third call saw the whole exchange: question, bad reply, errors, bad reply, errors.
        List<Turn> third = model.calls.get(2);
        assertEquals(List.of("user", "assistant", "user", "assistant", "user"), third.stream().map(Turn::role).toList());
        assertTrue(third.get(4).text().contains("/rating: must have a maximum value of 5"));
    }

    @Test
    void givesUpAfterMaxAttemptsWithEveryAttemptReported() {
        var model = new ScriptedModel("nope", "still nope", "no");
        var e = assertThrows(ExtractionFailedException.class,
                () -> extractor.extract(model, "review", new ExtractRequest("text", null, null)));
        assertEquals(3, e.attempts().size());
        assertEquals(3, model.calls.size());
    }

    @Test
    void theMeetingPromptGetsTodaysDate() {
        var model = new ScriptedModel("""
                {"title":"Lunch","date":"2026-12-15","time":"13:00","attendees":["Sam"],"location":null}""");
        extractor.extract(model, "meeting", new ExtractRequest("Lunch with Sam next Tuesday at 1pm", null, null));
        assertTrue(model.calls.get(0).get(0).text().contains("Today is Wednesday 2026-12-09."));
    }

    @Test
    void badInputIsRejectedBeforeAnyCall() {
        var model = new ScriptedModel();
        assertThrows(IllegalArgumentException.class,
                () -> extractor.extract(model, "review", new ExtractRequest(" ", null, null)));
        assertThrows(IllegalArgumentException.class,
                () -> extractor.extract(model, "review", new ExtractRequest("text", "yaml", null)));
        assertThrows(ExtractionTaskNotFoundException.class,
                () -> extractor.extract(model, "horoscope", new ExtractRequest("text", null, null)));
        assertTrue(model.calls.isEmpty());
    }
}
