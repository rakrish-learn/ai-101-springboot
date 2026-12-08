package com.example.ai101.tools;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

@Component
public class CurrentTimeTool implements AgentTool {

    private final Clock clock;

    public CurrentTimeTool() {
        this(Clock.systemUTC());
    }

    CurrentTimeTool(Clock clock) {
        this.clock = clock;
    }

    @Override
    public String name() {
        return "get_current_time";
    }

    @Override
    public String description() {
        return "Returns the current date, time and day of week in a given IANA time zone. "
                + "Use it whenever the answer depends on today's date or the current time.";
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of("timezone", Map.of(
                "type", "string",
                "description", "IANA time zone id, e.g. Europe/London or America/New_York. Use UTC if unknown."));
    }

    @Override
    public String execute(Map<String, Object> input) {
        String tz = String.valueOf(input.get("timezone"));
        try {
            ZonedDateTime now = ZonedDateTime.now(clock.withZone(ZoneId.of(tz)));
            return now.format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm:ss z (xxx)", Locale.ENGLISH));
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("Unknown time zone: " + tz);
        }
    }
}
