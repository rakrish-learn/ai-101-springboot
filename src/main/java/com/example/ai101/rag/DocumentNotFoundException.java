package com.example.ai101.rag;

/** No document with that id. Returned as 404. */
public class DocumentNotFoundException extends RuntimeException {
    public DocumentNotFoundException(String id) {
        super("No document '" + id + "'. GET /api/rag/documents lists them.");
    }
}
