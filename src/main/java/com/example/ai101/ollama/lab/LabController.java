package com.example.ai101.ollama.lab;

import com.example.ai101.ollama.lab.LabApi.*;
import org.springframework.web.bind.annotation.*;

/**
 * Experiments for the LLM fundamentals (AI-101 step 4), on the local model: free. The tokens experiment can
 * also count with Claude's tokenizer, which is free too (no model runs) but needs an API key.
 */
@RestController
@RequestMapping("/api/lab")
public class LabController {

    private final Lab lab;

    public LabController(Lab lab) {
        this.lab = lab;
    }

    /** How many tokens a text is, for Llama and (optionally) Claude. */
    @PostMapping("/tokens")
    public TokensResponse tokens(@RequestBody TokensRequest request) {
        return lab.tokens(request);
    }

    /** Every token the model writes, with its top candidates and their probabilities. */
    @PostMapping("/next-tokens")
    public NextTokensResponse nextTokens(@RequestBody NextTokensRequest request) {
        return lab.nextTokens(request);
    }

    /** The same prompt several times at several temperatures. */
    @PostMapping("/temperature")
    public TemperatureResponse temperature(@RequestBody TemperatureRequest request) {
        return lab.temperature(request);
    }

    /** A secret at the start of a long text: does the model still see it? */
    @PostMapping("/context")
    public ContextResponse context(@RequestBody(required = false) ContextRequest request) {
        return lab.context(request == null ? new ContextRequest(null, null, null) : request);
    }

    /** What's in the model file: parameters, quantization, context length, and how fast it runs here. */
    @GetMapping("/model")
    public ModelResponse model(@RequestParam(required = false) String name) {
        return lab.model(name);
    }
}
