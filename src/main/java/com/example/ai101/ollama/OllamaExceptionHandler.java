package com.example.ai101.ollama;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

/** Errors from the local Ollama server. */
@RestControllerAdvice
public class OllamaExceptionHandler {

    private final String ollamaModel;

    public OllamaExceptionHandler(@Value("${ollama.model}") String ollamaModel) {
        this.ollamaModel = ollamaModel;
    }

    /** Ollama server not reachable. Deliberately no fallback to Claude - that would cost money. */
    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<Map<String, String>> ollamaDown(ResourceAccessException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "Ollama not reachable - start it with `ollama serve` (" + e.getMessage() + ")"));
    }

    /** Ollama answered with an error, most often because the model hasn't been downloaded. */
    @ExceptionHandler(RestClientResponseException.class)
    public ResponseEntity<Map<String, String>> ollamaError(RestClientResponseException e) {
        String hint = e.getStatusCode().value() == 404 ? " - run `ollama pull " + ollamaModel + "`" : "";
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", "Ollama error (" + e.getStatusCode().value() + "): "
                        + e.getResponseBodyAsString() + hint));
    }
}
