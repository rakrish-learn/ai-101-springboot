package com.example.ai101.rag;

import java.util.List;

/** Turns text into vectors. Documents and questions may be embedded differently (see the prefixes). */
public interface Embedder {

    /** The embedding model: every vector in a store must come from the same one. */
    String model();

    List<float[]> embedDocuments(List<String> texts);

    float[] embedQuery(String text);

    /** The texts as they are, no prefix (the lab). */
    List<float[]> embedRaw(List<String> texts);
}
