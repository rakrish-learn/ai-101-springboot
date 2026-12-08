package com.example.ai101.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Errors common to every model. Provider-specific errors are handled next to their provider:
 * claude/ClaudeExceptionHandler and llama/OllamaExceptionHandler.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    /** Model refused, or a tool loop gave up. */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> unprocessable(IllegalStateException e) {
        return ResponseEntity.status(422).body(Map.of("error", e.getMessage()));
    }
}
