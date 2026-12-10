package com.example.ai101.rag;

import com.example.ai101.rag.RagApi.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** RAG over this project's docs and your own texts, with local models. Free. */
@RestController
@RequestMapping("/api")
public class RagController {

    private final RagService rag;

    public RagController(RagService rag) {
        this.rag = rag;
    }

    @PostMapping("/rag/index-docs")
    public IndexResult indexDocs() {
        return rag.indexProjectDocs();
    }

    @PostMapping("/rag/documents")
    public DocumentView add(@RequestBody AddDocumentRequest request) {
        return rag.add(request.title(), request.text(), "api");
    }

    @GetMapping("/rag/documents")
    public List<DocumentView> documents() {
        return rag.documents();
    }

    @DeleteMapping("/rag/documents/{id}")
    public ResponseEntity<Void> remove(@PathVariable String id) {
        rag.remove(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/rag/documents")
    public Map<String, Integer> removeAll() {
        return Map.of("deleted", rag.removeAll());
    }

    /** Retrieval only: the closest chunks and their scores. No chat model runs. */
    @PostMapping("/rag/search")
    public SearchResponse search(@RequestBody SearchRequest request) {
        return rag.search(request);
    }

    /** Retrieval, then an answer from the chat model that cites the chunks. */
    @PostMapping("/rag/ask")
    public AskResponse ask(@RequestBody AskRequest request) {
        return rag.ask(request);
    }

    /** The lab: how close in meaning the embedding model finds each pair of texts. */
    @PostMapping("/lab/embeddings")
    public EmbeddingsResponse embeddings(@RequestBody EmbeddingsRequest request) {
        return rag.similarities(request);
    }
}
