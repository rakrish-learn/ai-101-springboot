package com.example.ai101.prompts;

import com.example.ai101.api.ModelOptions;
import com.example.ai101.ollama.OllamaClient;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Prompt templates: fill one in and send it to the local model. Each request is on its own (no conversation),
 * so two templates can be compared on the same input. Local models only, so it is free to experiment.
 */
@RestController
@RequestMapping("/api/prompts")
public class PromptController {

    /** One template, as listed by GET /api/prompts. */
    public record TemplateView(String name, String description, Set<String> placeholders, String text) {}

    /**
     * @param values  a value for every placeholder, e.g. {"text": "..."}
     * @param system  optional system prompt; leave it out for the default, "" for none
     * @param options optional sampling settings
     */
    public record PromptRequest(Map<String, String> values, String system, ModelOptions options) {}

    /** The reply, with the exact prompt that was sent, so you can see what the template produced. */
    public record PromptResponse(String template, String model, String system, String prompt, String reply) {}

    private final PromptTemplates templates;
    private final OllamaClient ollama;
    private final String defaultSystemPrompt;

    public PromptController(PromptTemplates templates, OllamaClient ollama,
                            @Value("${chat.system-prompt:}") String defaultSystemPrompt) {
        this.templates = templates;
        this.ollama = ollama;
        this.defaultSystemPrompt = defaultSystemPrompt;
    }

    @GetMapping
    public List<TemplateView> list() {
        return templates.all().stream()
                .map(t -> new TemplateView(t.name(), t.description(), t.placeholders(), t.text()))
                .toList();
    }

    @PostMapping("/{name}")
    public PromptResponse run(@PathVariable String name, @RequestBody(required = false) PromptRequest request) {
        PromptRequest req = request == null ? new PromptRequest(null, null, null) : request;
        PromptTemplate template = templates.get(name);
        String prompt = template.fill(req.values());
        String system = req.system() != null ? req.system() : defaultSystemPrompt;
        AiTrace.log.info("template {}: {}", name, AiTrace.preview(prompt));

        String reply = ollama.chat(system, List.of(Map.of("role", "user", "content", prompt)), List.of(),
                req.options()).content();
        return new PromptResponse(name, ollama.model(), system, prompt, reply);
    }
}
