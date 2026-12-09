package com.example.ai101.extract;

import com.example.ai101.extract.ExtractApi.Attempt;

import java.util.List;

/** Still no valid answer after every attempt. Returned as 422, with all the attempts. */
public class ExtractionFailedException extends RuntimeException {

    private final List<Attempt> attempts;

    public ExtractionFailedException(String task, List<Attempt> attempts) {
        super("No valid answer for '" + task + "' after " + attempts.size()
                + " attempt(s). Limit: extract.max-attempts. See 'attempts' for each reply and its errors.");
        this.attempts = List.copyOf(attempts);
    }

    public List<Attempt> attempts() {
        return attempts;
    }
}
