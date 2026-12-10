package com.example.ai101.openaicompat;

import com.example.ai101.extract.ExtractApi.ExtractRequest;
import com.example.ai101.extract.ExtractApi.ExtractResponse;
import com.example.ai101.extract.Extractor;
import org.springframework.web.bind.annotation.*;

/** Structured output from the local model (default ollama.model): text in, validated JSON out. Free per call. */
@RestController
@RequestMapping("/api/extract")
public class LocalExtractController {

    private final Extractor extractor;
    private final OpenAiCompatStructuredModel model;

    public LocalExtractController(Extractor extractor, OpenAiCompatStructuredModel model) {
        this.extractor = extractor;
        this.model = model;
    }

    @PostMapping("/{task}")
    public ExtractResponse extract(@PathVariable String task, @RequestBody ExtractRequest request) {
        return extractor.extract(model, task, request);
    }
}
