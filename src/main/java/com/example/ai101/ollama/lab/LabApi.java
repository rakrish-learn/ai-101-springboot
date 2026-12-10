package com.example.ai101.ollama.lab;

import com.example.ai101.api.ModelOptions;

import java.util.List;
import java.util.Map;

/** Request and response bodies of the /api/lab experiments. */
public final class LabApi {

    private LabApi() {}

    static String require(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("'" + name + "' must not be empty");
        return value;
    }

    // --- tokens ---

    /** Every experiment takes an optional {@code model}: any installed local model (default ollama.model). */
    static String model(String requested, String fallback) {
        return requested == null || requested.isBlank() ? fallback : requested.strip();
    }

    /** @param claude also count with Claude's tokenizer (free, needs an API key). Default true. */
    public record TokensRequest(String text, Boolean claude, String model) {
        public TokensRequest(String text, Boolean claude) {
            this(text, claude, null);
        }
    }

    /** {@code tokens} null with an {@code error} when that count wasn't possible. */
    public record TokenCount(String model, Long tokens, Double charactersPerToken, String error) {}

    /**
     * The token counts come from the models. {@code characters} (Unicode code points, so an emoji is 1) and
     * {@code words} (text between spaces; rough for code, and a whole run of Japanese is one) are counted
     * by the app, for comparison.
     */
    public record TokensResponse(String text, int characters, int words, TokenCount llama, TokenCount claude) {}

    // --- next tokens ---

    /**
     * @param top       how many candidates to show per position (1 to 10, default 5)
     * @param maxTokens how many tokens to write (1 to 200, default 30)
     * @param options   default temperature 0, so the most likely token is always the one chosen
     */
    public record NextTokensRequest(String prompt, Integer top, Integer maxTokens, ModelOptions options, String model) {
        public NextTokensRequest(String prompt, Integer top, Integer maxTokens, ModelOptions options) {
            this(prompt, top, maxTokens, options, null);
        }
    }

    /** {@code probability} in percent. */
    public record Candidate(String token, double probability) {}

    public record Position(String token, double probability, List<Candidate> candidates) {}

    /** {@code leastSure}: the chosen tokens with the lowest probability - where the model was guessing. */
    public record NextTokensResponse(String model, String reply, List<Position> tokens, List<Position> leastSure) {}

    // --- temperature ---

    /**
     * @param runs         answers per temperature (1 to 10, default 5)
     * @param temperatures default [0, 0.7, 1.5]; at most 5, each 0 to 2
     * @param maxTokens    longest answer (1 to 200, default 60)
     */
    public record TemperatureRequest(String prompt, Integer runs, List<Double> temperatures, Integer maxTokens,
                                     String model) {
        public TemperatureRequest(String prompt, Integer runs, List<Double> temperatures, Integer maxTokens) {
            this(prompt, runs, temperatures, maxTokens, null);
        }
    }

    public record TemperatureResult(double temperature, int distinctAnswers, List<String> answers) {}

    public record TemperatureResponse(String model, String prompt, List<TemperatureResult> results) {}

    // --- context window ---

    /**
     * @param fillerNotes how many filler sentences follow the secret (10 to 3000, default 300, ~14 tokens each)
     * @param numCtx      the context window to use; null for Ollama's default
     */
    public record ContextRequest(Integer fillerNotes, Integer numCtx, String model) {
        public ContextRequest(Integer fillerNotes, Integer numCtx) {
            this(fillerNotes, numCtx, null);
        }
    }

    /**
     * @param textTokens the whole text, counted
     * @param tokensRead what the model actually read (with the chat template), from Ollama's statistics
     * @param found      whether the reply contains the secret
     */
    public record ContextResponse(String model, Integer numCtx, String secret, int textTokens, int tokensRead,
                                  boolean cutOff, String reply, boolean found, String explanation) {}

    // --- model ---

    public record Speed(int promptTokens, double promptTokensPerSecond, int outputTokens, double outputTokensPerSecond) {}

    public record ModelResponse(String model, String family, long parameters, String parameterSize,
                                String quantization, double fileSizeGb, double bitsPerParameter,
                                double sizeAt16BitGb, long maxContextTokens, long vocabularySize, long layers,
                                long embeddingLength, List<String> capabilities, String license, Speed speed,
                                Map<String, String> explanations) {}
}
