package com.example.ai101.extract;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The task files, and validation of answers against their schemas. No model involved. */
class ExtractionTasksTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ExtractionTasks tasks = new ExtractionTasks();

    private List<String> errors(String task, String json) {
        return tasks.get(task).validate(JSON.readTree(json));
    }

    @Test
    void readsEveryTaskWithItsPrompt() {
        assertEquals(List.of("contact", "meeting", "review"), tasks.all().stream().map(ExtractionTask::name).toList());
        tasks.all().forEach(t -> {
            assertFalse(t.description().isBlank(), t.name() + " needs a # description");
            assertTrue(t.usesPlaceholder("text"), t.name() + " prompt needs {{text}}");
        });
        assertTrue(tasks.get("meeting").usesPlaceholder("today"));
    }

    @Test
    void everyObjectForbidsExtraProperties() {
        // Claude's structured outputs require additionalProperties: false on every object.
        tasks.all().forEach(t -> assertObjectsClosed(t.name(), t.schema()));
    }

    private static void assertObjectsClosed(String task, JsonNode node) {
        if (node.isObject()) {
            if ("object".equals(node.path("type").asString(""))) {
                assertFalse(node.path("additionalProperties").asBoolean(true), task + ": object without additionalProperties: false");
            }
            node.properties().forEach(e -> assertObjectsClosed(task, e.getValue()));
        } else if (node.isArray()) {
            node.forEach(item -> assertObjectsClosed(task, item));
        }
    }

    @Test
    void aValidReviewPasses() {
        assertEquals(List.of(), errors("review", """
                {"sentiment":"mixed","rating":3,"pros":["gorgeous screen"],"cons":["gets hot"],"summary":"Nice but hot."}
                """));
    }

    @Test
    void ruleBreakingReviewsFailWithReadableErrors() {
        List<String> e = errors("review", """
                {"sentiment":"so-so","rating":7,"pros":[],"cons":[],"summary":"x","stars":4}
                """);
        assertEquals(3, e.size(), e.toString());
        assertTrue(e.stream().anyMatch(m -> m.contains("sentiment")));
        assertTrue(e.stream().anyMatch(m -> m.contains("rating") && m.contains("5")));
        assertTrue(e.contains("top level: property 'stars' is not defined in the schema and the schema does not allow additional properties"), e.toString());
        assertTrue(e.contains("/rating: must have a maximum value of 5"), e.toString());

        List<String> missing = errors("review", """
                {"sentiment":"mixed","rating":3,"pros":[],"cons":[]}
                """);
        assertTrue(missing.toString().contains("summary"), missing.toString());
    }

    @Test
    void nullableFieldsAcceptNullButFormatsAreChecked() {
        assertEquals(List.of(), errors("contact", """
                {"name":"Sam Lee","email":null,"phone":null,"company":null}
                """));
        assertFalse(errors("contact", """
                {"name":"Sam Lee","email":"not an email","phone":null,"company":null}
                """).isEmpty());
        assertFalse(errors("meeting", """
                {"title":"Lunch","date":"next Tuesday","time":"13:00","attendees":["Sam"],"location":null}
                """).isEmpty());
        assertEquals(List.of(), errors("meeting", """
                {"title":"Lunch","date":"2026-12-15","time":"13:00","attendees":["Sam"],"location":null}
                """));
    }
}
