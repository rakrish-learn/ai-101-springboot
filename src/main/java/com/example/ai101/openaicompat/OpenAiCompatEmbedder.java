package com.example.ai101.openaicompat;

import com.example.ai101.rag.Embedder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Embeddings through the OpenAI-compatible API, in batches. Some models are trained with a prefix that says what
 * the text is for (nomic-embed-text: "search_query: " and "search_document: "); they're set in
 * {@code rag.query-prefix} and {@code rag.document-prefix}, empty for models that don't use them.
 */
@Component
public class OpenAiCompatEmbedder implements Embedder {

    private static final int BATCH = 32;

    private final OpenAiCompatClient client;
    private final String model;
    private final String queryPrefix;
    private final String documentPrefix;

    public OpenAiCompatEmbedder(OpenAiCompatClient client, @Value("${rag.embedding-model}") String model,
                                @Value("${rag.query-prefix:}") String queryPrefix,
                                @Value("${rag.document-prefix:}") String documentPrefix) {
        this.client = client;
        this.model = model;
        this.queryPrefix = withSpace(queryPrefix);
        this.documentPrefix = withSpace(documentPrefix);
    }

    /** "search_query:" becomes "search_query: " (a trailing space in a properties file is easy to lose). */
    private static String withSpace(String prefix) {
        return prefix == null || prefix.isBlank() ? "" : prefix.strip() + " ";
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        return embedRaw(texts.stream().map(t -> documentPrefix + t).toList());
    }

    @Override
    public float[] embedQuery(String text) {
        return embedRaw(List.of(queryPrefix + text)).getFirst();
    }

    @Override
    public List<float[]> embedRaw(List<String> texts) {
        List<float[]> vectors = new ArrayList<>();
        for (int from = 0; from < texts.size(); from += BATCH) {
            vectors.addAll(client.embed(model, texts.subList(from, Math.min(texts.size(), from + BATCH))).vectors());
        }
        return vectors;
    }
}
