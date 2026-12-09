package com.example.ai101.extract;

import com.example.ai101.api.ModelOptions;
import com.example.ai101.extract.ExtractApi.Attempt;
import com.example.ai101.extract.ExtractApi.ExtractRequest;
import com.example.ai101.extract.ExtractApi.ExtractResponse;
import com.example.ai101.extract.StructuredModel.Turn;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns text into validated JSON with any {@link StructuredModel}:
 * <ol>
 *   <li>Ask, with the task's prompt and its JSON Schema.</li>
 *   <li>Parse the reply and validate it against the full schema.</li>
 *   <li>If it is invalid, send the errors back and ask again, up to extract.max-attempts times.</li>
 * </ol>
 * Even when the provider enforces the schema, the values are still checked here: a provider guarantees the
 * shape, not that a rating is between 1 and 5 or that an email address is real.
 */
@Service
public class Extractor {

    static final String SYSTEM = "You extract information from text into JSON. Use only facts stated in the text. "
            + "Reply with the JSON object only.";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern CODE_FENCE = Pattern.compile("^```[a-zA-Z]*\\s*(.*?)\\s*```$", Pattern.DOTALL);
    private static final DateTimeFormatter TODAY = DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd", Locale.ENGLISH);

    private final ExtractionTasks tasks;
    private final int maxAttempts;
    private final Clock clock;

    @Autowired
    public Extractor(ExtractionTasks tasks, @Value("${extract.max-attempts:3}") int maxAttempts) {
        this(tasks, maxAttempts, Clock.systemDefaultZone());
    }

    Extractor(ExtractionTasks tasks, int maxAttempts, Clock clock) {
        this.tasks = tasks;
        this.maxAttempts = maxAttempts;
        this.clock = clock;
    }

    /**
     * @throws ExtractionTaskNotFoundException unknown task (404)
     * @throws ExtractionFailedException       no valid answer after every attempt (422)
     */
    public ExtractResponse extract(StructuredModel model, String taskName, ExtractRequest request) {
        String text = request.requireText();
        ExtractMode mode = ExtractMode.parse(request.mode());
        ExtractionTask task = tasks.get(taskName);
        ModelOptions options = request.options();

        List<Turn> turns = new ArrayList<>();
        turns.add(new Turn("user", firstPrompt(task, text)));
        List<Attempt> attempts = new ArrayList<>();

        for (int i = 1; i <= maxAttempts; i++) {
            AiTrace.log.info("extract {} (mode {}): attempt {}", taskName, mode.label(), i);
            String reply = model.reply(SYSTEM, turns, task.schema(), mode, options);

            JsonNode data = null;
            List<String> errors;
            try {
                data = JSON.readTree(stripCodeFence(reply));
                errors = data == null || data.isMissingNode() ? List.of("The reply is empty.") : task.validate(data);
            } catch (JacksonException e) {
                errors = List.of("The reply is not valid JSON: " + e.getOriginalMessage());
            }
            attempts.add(new Attempt(reply, errors));

            if (errors.isEmpty()) {
                AiTrace.log.info("extract {}: valid on attempt {}", taskName, i);
                return new ExtractResponse(taskName, model.model(), mode.label(), data, attempts);
            }
            AiTrace.log.info("extract {}: attempt {} invalid: {}", taskName, i, errors);

            // Show the model its own reply and what is wrong with it, then ask again.
            turns.add(new Turn("assistant", reply));
            turns.add(new Turn("user", "Your reply was not valid:\n- " + String.join("\n- ", errors)
                    + "\nReply again with only the corrected JSON object."));
        }
        throw new ExtractionFailedException(taskName, attempts);
    }

    /** The task's prompt, then the schema, so the model knows the exact shape in every mode. */
    private String firstPrompt(ExtractionTask task, String text) {
        String prompt = task.prompt(Map.of("text", text, "today", LocalDate.now(clock).format(TODAY)));
        return prompt + "\n\nReply with only a JSON object that matches this JSON Schema:\n"
                + JSON.writerWithDefaultPrettyPrinter().writeValueAsString(task.schema());
    }

    /** Models often wrap JSON in a Markdown code block (```json ... ```), so that much is tolerated. */
    static String stripCodeFence(String reply) {
        String trimmed = reply == null ? "" : reply.strip();
        Matcher m = CODE_FENCE.matcher(trimmed);
        return m.matches() ? m.group(1) : trimmed;
    }
}
