package com.example.ai101.api;

import com.example.ai101.conversation.ConversationBusyException;
import com.example.ai101.conversation.ConversationNotFoundException;
import com.example.ai101.extract.ExtractionFailedException;
import com.example.ai101.extract.ExtractionTaskNotFoundException;
import com.example.ai101.prompts.PromptTemplateNotFoundException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Errors common to every model: 400 bad input (also a conversation used on the wrong endpoint, or with a
 * different system prompt), 404 unknown conversation, prompt template or extraction task, 409 conversation busy, 422 model refused or tool loop gave up.
 * Provider-specific errors are handled next to their provider:
 * claude/ClaudeExceptionHandler and ollama/OllamaExceptionHandler.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(ConversationNotFoundException.class)
    public ResponseEntity<Map<String, String>> notFound(ConversationNotFoundException e) {
        return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(PromptTemplateNotFoundException.class)
    public ResponseEntity<Map<String, String>> noTemplate(PromptTemplateNotFoundException e) {
        return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(ExtractionTaskNotFoundException.class)
    public ResponseEntity<Map<String, String>> noTask(ExtractionTaskNotFoundException e) {
        return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(com.example.ai101.rag.DocumentNotFoundException.class)
    public ResponseEntity<Map<String, String>> noDocument(com.example.ai101.rag.DocumentNotFoundException e) {
        return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
    }

    /** No valid JSON after every attempt: the attempts show what the model replied and why it was rejected. */
    @ExceptionHandler(ExtractionFailedException.class)
    public ResponseEntity<Map<String, Object>> extractionFailed(ExtractionFailedException e) {
        return ResponseEntity.status(422).body(Map.of("error", e.getMessage(), "attempts", e.attempts()));
    }

    @ExceptionHandler(ConversationBusyException.class)
    public ResponseEntity<Map<String, String>> busy(ConversationBusyException e) {
        return ResponseEntity.status(409).body(Map.of("error", e.getMessage()));
    }

    /** Model refused, or a tool loop gave up. */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> unprocessable(IllegalStateException e) {
        return ResponseEntity.status(422).body(Map.of("error", e.getMessage()));
    }
}
