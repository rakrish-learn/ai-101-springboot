package com.example.ai101.rag;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The simplest vector store: a list, searched by comparing the question with every chunk. Fine for thousands of
 * chunks; vector databases (pgvector, Qdrant, ...) add an index so they don't have to compare with all of them.
 * Lost on restart.
 */
@Component
public class InMemoryVectorStore implements VectorStore {

    private final List<Entry> entries = new ArrayList<>();
    private String embeddingModel;

    @Override
    public synchronized void add(String model, List<Entry> added) {
        if (embeddingModel != null && !entries.isEmpty() && !embeddingModel.equals(model)) {
            throw new IllegalArgumentException("The store holds vectors from " + embeddingModel + "; vectors from " + model
                    + " can't be compared with them. Delete the documents first (DELETE /api/rag/documents).");
        }
        embeddingModel = model;
        for (Entry e : added) entries.add(new Entry(e.documentId(), e.documentTitle(), e.section(), e.text(), normalize(e.vector())));
    }

    @Override
    public synchronized List<Match> search(float[] query, int topK) {
        float[] q = normalize(query);
        return entries.stream()
                .map(e -> new Match(e, dot(q, e.vector())))
                .sorted(Comparator.comparingDouble(Match::score).reversed())
                .limit(topK)
                .toList();
    }

    @Override
    public synchronized int removeDocument(String documentId) {
        int before = entries.size();
        entries.removeIf(e -> e.documentId().equals(documentId));
        return before - entries.size();
    }

    @Override
    public synchronized int size() {
        return entries.size();
    }

    @Override
    public synchronized void clear() {
        entries.clear();
        embeddingModel = null;
    }

    /** Scaled to length 1: then the cosine similarity of two vectors is just their dot product. */
    static float[] normalize(float[] v) {
        double length = Math.sqrt(dot(v, v));
        if (length == 0) throw new IllegalArgumentException("A vector of zeros can't be compared");
        float[] unit = new float[v.length];
        for (int i = 0; i < v.length; i++) unit[i] = (float) (v[i] / length);
        return unit;
    }

    static double dot(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException("Vectors of different sizes (" + a.length + " and " + b.length + ")");
        }
        double sum = 0;
        for (int i = 0; i < a.length; i++) sum += a[i] * b[i];
        return sum;
    }
}
