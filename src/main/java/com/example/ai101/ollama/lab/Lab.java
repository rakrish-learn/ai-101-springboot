package com.example.ai101.ollama.lab;

import com.example.ai101.claude.ClaudeTokenCounter;
import com.example.ai101.ollama.lab.LabApi.*;
import com.example.ai101.ollama.OllamaClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.*;

/**
 * Experiments that make the inside of a model visible: tokens, next-token probabilities, temperature, the
 * context window, and what the model file contains. Local model only (free), except the optional Claude token
 * count, which is free too.
 */
@Service
public class Lab {

    private final OllamaClient ollama;
    private final ClaudeTokenCounter claude;
    private final Random random;

    @Autowired
    public Lab(OllamaClient ollama, ClaudeTokenCounter claude) {
        this(ollama, claude, new Random());
    }

    Lab(OllamaClient ollama, ClaudeTokenCounter claude, Random random) {
        this.ollama = ollama;
        this.claude = claude;
        this.random = random;
    }

    // --- 1. Tokens: what the model actually reads ---

    public TokensResponse tokens(TokensRequest request) {
        String text = LabApi.require(request.text(), "text");
        String model = LabApi.model(request.model(), ollama.model());
        int localTokens = ollama.countTokens(model, text);
        TokenCount llama = new TokenCount(model, (long) localTokens, perToken(text, localTokens), null);

        TokenCount claudeCount = null;
        if (request.claude() == null || request.claude()) {
            try {
                long n = claude.count(text);
                claudeCount = new TokenCount(claude.model(), n, perToken(text, n), null);
            } catch (RuntimeException e) {
                // Most often: no API key set. The Llama count still stands on its own.
                claudeCount = new TokenCount(claude.model(), null, null, "Not counted: " + e.getMessage());
            }
        }
        int characters = text.codePointCount(0, text.length());
        int words = text.isBlank() ? 0 : text.trim().split("\\s+").length;
        return new TokensResponse(text, characters, words, llama, claudeCount);
    }

    // --- 2. Next-token prediction: the model's candidates at every step ---

    public NextTokensResponse nextTokens(NextTokensRequest request) {
        String prompt = LabApi.require(request.prompt(), "prompt");
        String model = LabApi.model(request.model(), ollama.model());
        int top = within(request.top(), 1, 10, 5, "top");
        int maxTokens = within(request.maxTokens(), 1, 200, 30, "maxTokens");
        Map<String, Object> options = new LinkedHashMap<>(
                request.options() != null ? request.options().toOllama() : Map.of("temperature", 0.0));
        options.put("num_predict", maxTokens);

        JsonNode response = ollama.call("/api/chat", Map.of("model", model, "stream", false,
                "messages", List.of(Map.of("role", "user", "content", prompt)),
                "logprobs", true, "top_logprobs", top, "options", options));

        List<Position> positions = new ArrayList<>();
        for (JsonNode step : response.path("logprobs")) {
            List<Candidate> candidates = new ArrayList<>();
            for (JsonNode c : step.path("top_logprobs")) {
                candidates.add(new Candidate(c.path("token").asString(""), percent(c.path("logprob").asDouble())));
            }
            positions.add(new Position(step.path("token").asString(""), percent(step.path("logprob").asDouble()), candidates));
        }
        List<Position> leastSure = positions.stream()
                .sorted(Comparator.comparingDouble(Position::probability))
                .limit(5)
                .toList();
        return new NextTokensResponse(model, response.path("message").path("content").asString(""),
                positions, leastSure);
    }

    // --- 3. Temperature: the same question, many times ---

    public TemperatureResponse temperature(TemperatureRequest request) {
        String prompt = LabApi.require(request.prompt(), "prompt");
        String model = LabApi.model(request.model(), ollama.model());
        int runs = within(request.runs(), 1, 10, 5, "runs");
        int maxTokens = within(request.maxTokens(), 1, 200, 60, "maxTokens");
        List<Double> temperatures = request.temperatures() == null || request.temperatures().isEmpty()
                ? List.of(0.0, 0.7, 1.5) : request.temperatures();
        if (temperatures.size() > 5) throw new IllegalArgumentException("'temperatures': at most 5 values");
        for (Double t : temperatures) {
            if (t == null || t < 0 || t > 2) throw new IllegalArgumentException("'temperatures': each must be 0 to 2");
        }

        List<TemperatureResult> results = new ArrayList<>();
        for (double t : temperatures) {
            List<String> answers = new ArrayList<>();
            for (int i = 0; i < runs; i++) {
                JsonNode response = ollama.call("/api/chat", Map.of("model", model, "stream", false,
                        "messages", List.of(Map.of("role", "user", "content", prompt)),
                        "options", Map.of("temperature", t, "num_predict", maxTokens)));
                answers.add(response.path("message").path("content").asString("").strip());
            }
            results.add(new TemperatureResult(t, new HashSet<>(answers).size(), answers));
        }
        return new TemperatureResponse(model, prompt, results);
    }

    // --- 4. Context window: a secret at the start of a long text ---

    public ContextResponse context(ContextRequest request) {
        int notes = within(request.fillerNotes(), 10, 3000, 300, "fillerNotes");
        String model = LabApi.model(request.model(), ollama.model());
        Integer numCtx = request.numCtx();
        if (numCtx != null && numCtx < 256) throw new IllegalArgumentException("'numCtx' must be at least 256");

        String secret = String.valueOf(1000 + random.nextInt(9000));
        String text = "Remember this: the secret code is " + secret + ".\n\n" + filler(notes)
                + "\n\nWhat is the secret code? Answer with the number only.";
        int textTokens = ollama.countTokens(model, text);

        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", 0.0);
        options.put("num_predict", 20);
        if (numCtx != null) options.put("num_ctx", numCtx);
        JsonNode response = ollama.call("/api/chat", Map.of("model", model, "stream", false,
                "messages", List.of(Map.of("role", "user", "content", text)), "options", options));

        int tokensRead = response.path("prompt_eval_count").asInt();
        String reply = response.path("message").path("content").asString("").strip();
        boolean found = reply.contains(secret);
        boolean cutOff = tokensRead < textTokens;
        String explanation = cutOff
                ? "The text is " + textTokens + " tokens but the model read only " + tokensRead + ": the context window "
                  + "was too small, so Ollama silently dropped the start, where the secret was. "
                  + (found ? "The reply still has the secret: a lucky guess." : "The model answered anyway, without the secret.")
                : "The whole text fit (" + textTokens + " tokens; " + tokensRead + " read, including the chat template). "
                  + (found ? "The model found the secret." : "It all fit, yet the model missed the secret: long inputs can lose details.");
        return new ContextResponse(model, numCtx, secret, textTokens, tokensRead, cutOff, reply, found, explanation);
    }

    static String filler(int notes) {
        String[] topics = {"the weather was mild", "the train left on time", "the bakery sold bread",
                "the river was calm", "the library was quiet"};
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= notes; i++) {
            if (i > 1) text.append(' ');
            text.append("Note ").append(i).append(": On day ").append(i).append(", ").append(topics[i % topics.length]).append('.');
        }
        return text.toString();
    }

    // --- 5. The model file: parameters, quantization, context, speed ---

    public ModelResponse model() {
        return model(null);
    }

    public ModelResponse model(String requested) {
        String model = LabApi.model(requested, ollama.model());
        JsonNode show = ollama.show(model);
        JsonNode details = show.path("details");
        JsonNode info = show.path("model_info");
        String arch = info.path("general.architecture").asString("");
        long parameters = info.path("general.parameter_count").asLong();

        long fileBytes = 0;
        for (JsonNode m : ollama.tags().path("models")) {
            if (model.equals(m.path("name").asString())) fileBytes = m.path("size").asLong();
        }

        // A short generation, to measure speed: reading the prompt vs writing the answer.
        JsonNode run = ollama.call("/api/generate", Map.of("model", model, "stream", false,
                "prompt", "Write two sentences about the sea.", "options", Map.of("temperature", 0.0, "num_predict", 40)));
        Speed speed = new Speed(run.path("prompt_eval_count").asInt(),
                perSecond(run.path("prompt_eval_count").asLong(), run.path("prompt_eval_duration").asLong()),
                run.path("eval_count").asInt(),
                perSecond(run.path("eval_count").asLong(), run.path("eval_duration").asLong()));

        double fileGb = round(fileBytes / 1e9, 2);
        double bits = parameters == 0 ? 0 : round(fileBytes * 8.0 / parameters, 2);
        double at16Bit = round(parameters * 2 / 1e9, 1);
        List<String> capabilities = new ArrayList<>();
        show.path("capabilities").forEach(c -> capabilities.add(c.asString()));

        Map<String, String> explanations = new LinkedHashMap<>();
        explanations.put("parameters", "The numbers the model learned in training: " + String.format(Locale.ENGLISH, "%,d", parameters)
                + ". Every token passes through all of them, which is why bigger models are slower and need more memory.");
        explanations.put("quantization", details.path("quantization_level").asString("") + ": each parameter is stored in about "
                + bits + " bits instead of 16, so the file is " + fileGb + " GB instead of about " + at16Bit
                + " GB. A little less precise, much smaller and faster.");
        explanations.put("maxContextTokens", "The most this model was trained to read at once. Ollama uses a smaller "
                + "window by default (options.num_ctx sets it); a longer input is cut silently - see /api/lab/context.");
        explanations.put("speed", "Reading the prompt is much faster than writing: the prompt is processed all at once, "
                + "but the answer is written one token at a time. That's also why output tokens cost more on paid APIs.");

        return new ModelResponse(model, details.path("family").asString(""), parameters,
                details.path("parameter_size").asString(""), details.path("quantization_level").asString(""),
                fileGb, bits, at16Bit, info.path(arch + ".context_length").asLong(), info.path(arch + ".vocab_size").asLong(),
                info.path(arch + ".block_count").asLong(), info.path(arch + ".embedding_length").asLong(),
                capabilities, info.path("general.license").asString(""), speed, explanations);
    }

    // --- helpers ---

    private static int within(Integer value, int min, int max, int fallback, String name) {
        if (value == null) return fallback;
        if (value < min || value > max) throw new IllegalArgumentException("'" + name + "' must be " + min + " to " + max);
        return value;
    }

    /** A log-probability as a percentage, one decimal. */
    static double percent(double logprob) {
        return round(Math.exp(logprob) * 100, 1);
    }

    private static Double perToken(String text, long tokens) {
        return tokens == 0 ? null : round((double) text.codePointCount(0, text.length()) / tokens, 2);
    }

    private static double perSecond(long tokens, long nanos) {
        return nanos == 0 ? 0 : round(tokens / (nanos / 1e9), 1);
    }

    private static double round(double value, int decimals) {
        double factor = Math.pow(10, decimals);
        return Math.round(value * factor) / factor;
    }
}
