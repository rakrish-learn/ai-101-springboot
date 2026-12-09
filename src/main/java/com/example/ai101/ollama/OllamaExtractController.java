package com.example.ai101.ollama;

import com.example.ai101.extract.ExtractApi.ExtractRequest;
import com.example.ai101.extract.ExtractApi.ExtractResponse;
import com.example.ai101.extract.Extractor;
import org.springframework.web.bind.annotation.*;

/** Structured output from the local model: text in, validated JSON out. Free per call. */
@RestController
@RequestMapping("/api/extract")
public class OllamaExtractController {

    private final Extractor extractor;
    private final OllamaStructuredModel model;

    public OllamaExtractController(Extractor extractor, OllamaStructuredModel model) {
        this.extractor = extractor;
        this.model = model;
    }

    @PostMapping("/{task}")
    public ExtractResponse extract(@PathVariable String task, @RequestBody ExtractRequest request) {
        return extractor.extract(model, task, request);
    }
}
