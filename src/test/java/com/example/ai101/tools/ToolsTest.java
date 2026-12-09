package com.example.ai101.tools;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ToolsTest {

    private final CalculatorTool calc = new CalculatorTool();

    private String calc(String expr) {
        return calc.execute(Map.of("expression", expr));
    }

    @Test
    void calculatorHandlesPrecedenceAndParentheses() {
        assertEquals("14", calc("2 + 3 * 4"));
        assertEquals("20", calc("(2 + 3) * 4"));
        assertEquals("512", calc("2 ^ 3 ^ 2"));
        assertEquals("-1.5", calc("-3 / 2"));
        assertEquals("1", calc("7 % 3"));
        assertEquals("0.3", calc("0.1 + 0.2"));
        assertEquals("-4", calc("-2 ^ 2"));
        assertEquals("4", calc("(-2) ^ 2"));
        assertEquals("0.5", calc("2 ^ -1"));
        assertEquals("-8", calc("2 * -4"));
    }

    @Test
    void calculatorRejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> calc("2 +"));
        assertThrows(IllegalArgumentException.class, () -> calc("(1 + 2"));
        assertThrows(IllegalArgumentException.class, () -> calc("1 / 0"));
        assertThrows(IllegalArgumentException.class, () -> calc("rm -rf /"));
    }

    @Test
    void currentTimeUsesRequestedZone() {
        Clock fixed = Clock.fixed(Instant.parse("2026-12-08T12:00:00Z"), ZoneOffset.UTC);
        CurrentTimeTool tool = new CurrentTimeTool(fixed);
        assertEquals("Tuesday 2026-12-08 21:00:00 JST (+09:00)", tool.execute(Map.of("timezone", "Asia/Tokyo")));
        assertThrows(IllegalArgumentException.class, () -> tool.execute(Map.of("timezone", "Mars/Olympus")));
    }

    @Test
    void toolRunnerTurnsEveryProblemIntoAnErrorResultForTheModel() {
        ToolRunner runner = new ToolRunner(java.util.List.of(calc, new CurrentTimeTool()));

        ToolCall ok = runner.run("calculate", Map.of("expression", "6 * 7"));
        assertEquals("42", ok.output());
        assertFalse(ok.error());

        ToolCall badInput = runner.run("calculate", Map.of("expression", "1 / 0"));
        assertTrue(badInput.error());

        ToolCall unknown = runner.run("launch_rocket", Map.of());
        assertEquals("Unknown tool: launch_rocket", unknown.output());
        assertTrue(unknown.error());

        ToolCall noInput = runner.run("calculate", null);   // models sometimes send no arguments
        assertTrue(noInput.error());
    }

    @Test
    void definitionsAreStrict() {
        var def = calc.claudeDefinition();
        assertEquals("calculate", def.name());
        assertTrue(def.strict().orElse(false));
    }
}
