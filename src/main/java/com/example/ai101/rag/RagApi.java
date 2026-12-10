package com.example.ai101.rag;

import com.example.ai101.openaicompat.OpenAiCompatApi.TokenUsage;

import java.time.Instant;
import java.util.List;

/** Request and response bodies of /api/rag and /api/lab/embeddings. */
public final class RagApi {

    private RagApi() {}

    public record AddDocumentRequest(String title, String text) {}

    /** @param source "project-docs" for the indexed docs, "api" for documents added with POST /api/rag/documents */
    public record DocumentView(String id, String title, String source, int chunks, int characters, Instant addedAt) {}

    public record IndexResult(int documents, int chunks, double seconds, List<String> files) {}

    public record SearchRequest(String query, Integer topK) {}

    /** One retrieved chunk. {@code n} is the number the model cites it by, [n]. */
    public record Source(int n, String document, String section, double score, String text) {}

    public record SearchResponse(String query, String embeddingModel, List<Source> sources) {}

    /** @param model the chat model that answers; leave out for ollama.model */
    public record AskRequest(String question, Integer topK, String model) {}

    /**
     * @param citations the source numbers the answer cites, in order of first mention
     * @param sources   every retrieved chunk, cited or not
     * @param seconds   the whole request: embedding the question, searching, answering
     */
    public record AskResponse(String question, String model, String answer, List<Integer> citations,
                              List<Source> sources, TokenUsage usage, double seconds) {}

    public record EmbeddingsRequest(List<String> texts) {}

    public record VectorView(String text, int dimensions, List<Double> first) {}

    public record Similarity(String a, String b, double score) {}

    /** @param similarities every pair, most similar first */
    public record EmbeddingsResponse(String model, List<VectorView> vectors, List<Similarity> similarities) {}
}
