package com.example.ai101.openaicompat;

import java.util.List;

/** Request and response bodies of POST /api/compare. */
public final class CompareApi {

    private CompareApi() {}

    /**
     * @param models          1 or 2 installed models (at most models.max-loaded)
     * @param reasoningEffort "none" (thinking off where possible), "low", "medium", "high"; null = model default
     * @param maxTokens       most tokens each model may write, thinking included (1 to 8000, default 1500)
     */
    public record CompareRequest(String prompt, List<String> models, String system, String reasoningEffort,
                                 Integer maxTokens) {}

    /**
     * One model's answer. The standard API returns token counts but no timings, so {@code seconds} is measured
     * by the app: the whole call. {@code includedLoading} says whether the model had to be loaded into memory
     * first, which adds seconds. {@code error} is set (and the rest null) if this model failed; the others still run.
     */
    public record CompareResult(String model, String reply, String thinking, Integer promptTokens,
                                Integer completionTokens, Double seconds, Boolean includedLoading, String error) {

        static CompareResult failed(String model, String error) {
            return new CompareResult(model, null, null, null, null, null, null, error);
        }
    }

    public record CompareResponse(String prompt, List<CompareResult> results) {}
}
