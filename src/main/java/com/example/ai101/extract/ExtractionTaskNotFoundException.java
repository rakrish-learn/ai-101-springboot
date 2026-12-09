package com.example.ai101.extract;

import java.util.Set;

/** No extraction task with that name. Returned as 404. */
public class ExtractionTaskNotFoundException extends RuntimeException {
    public ExtractionTaskNotFoundException(String name, Set<String> known) {
        super("No extraction task '" + name + "'. Tasks: " + known);
    }
}
