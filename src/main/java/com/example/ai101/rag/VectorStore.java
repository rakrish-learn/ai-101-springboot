package com.example.ai101.rag;

import java.util.List;

/** Stores chunks with their vectors and finds the closest ones to a question's vector. */
public interface VectorStore {

    /** A stored chunk. {@code vector} is normalized to length 1. */
    record Entry(String documentId, String documentTitle, String section, String text, float[] vector) {}

    /** A search result: cosine similarity, from -1 to 1 (higher = closer in meaning). */
    record Match(Entry entry, double score) {}

    void add(String embeddingModel, List<Entry> entries);

    /** The {@code topK} closest entries, best first. */
    List<Match> search(float[] query, int topK);

    int removeDocument(String documentId);

    int size();

    void clear();
}
