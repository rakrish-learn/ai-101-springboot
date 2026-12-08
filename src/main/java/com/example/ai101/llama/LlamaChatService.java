package com.example.ai101.llama;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/** Plain chat with local Llama: one question, one Ollama call, no tools. */
@Service
public class LlamaChatService {

    private final OllamaClient ollama;

    public LlamaChatService(OllamaClient ollama) {
        this.ollama = ollama;
    }

    public String ask(String prompt) {
        return ollama.chat(List.of(Map.of("role", "user", "content", prompt)), List.of()).content();
    }

    public String model() {
        return ollama.model();
    }
}
