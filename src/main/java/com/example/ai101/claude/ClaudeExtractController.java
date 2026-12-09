package com.example.ai101.claude;

import com.example.ai101.extract.ExtractApi.ExtractRequest;
import com.example.ai101.extract.ExtractApi.ExtractResponse;
import com.example.ai101.extract.Extractor;
import org.springframework.web.bind.annotation.*;

/** Structured output from Claude. Every attempt is a billed call (at most extract.max-attempts). */
@RestController
@RequestMapping("/api/claude/extract")
public class ClaudeExtractController {

    private final Extractor extractor;
    private final ClaudeStructuredModel model;

    public ClaudeExtractController(Extractor extractor, ClaudeStructuredModel model) {
        this.extractor = extractor;
        this.model = model;
    }

    @PostMapping("/{task}")
    public ExtractResponse extract(@PathVariable String task, @RequestBody ExtractRequest request) {
        return extractor.extract(model, task, request);
    }
}
