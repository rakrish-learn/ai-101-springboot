package com.example.ai101.rag;

import com.example.ai101.api.ModelOptions;
import com.example.ai101.openaicompat.OpenAiCompatApi.TokenUsage;
import com.example.ai101.openaicompat.OpenAiCompatClient;
import com.example.ai101.rag.RagApi.*;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * RAG, retrieval-augmented generation: documents are cut into chunks and embedded once; a question is embedded,
 * the closest chunks are found, and the chat model answers from them, citing them by number.
 */
@Service
public class RagService {

    /** The instructions for answering from sources. The sources and the question go in the user message. */
    static final String SYSTEM_PROMPT = """
            Answer the question using only the numbered sources below. Cite the sources you use like [1] or [2], \
            right after the sentence they support. If the sources don't contain the answer, say that they don't \
            cover it, and don't answer from your own knowledge. Be brief.""";

    private static final Pattern CITATION = Pattern.compile("\\[(\\d+)]");
    private static final String PROJECT_DOCS = "project-docs";

    private final Embedder embedder;
    private final VectorStore store;
    private final OpenAiCompatClient chat;
    private final Chunker chunker;
    private final String defaultModel;
    private final Path docsRoot;
    private final int defaultTopK;
    private final int maxDocumentChars;
    private final int maxChunks;
    private final Map<String, DocumentView> documents = new LinkedHashMap<>();

    public RagService(Embedder embedder, VectorStore store, OpenAiCompatClient chat,
                      @Value("${ollama.model}") String defaultModel,
                      @Value("${rag.docs-root:.}") String docsRoot,
                      @Value("${rag.chunk-size:1200}") int chunkSize,
                      @Value("${rag.chunk-overlap:200}") int chunkOverlap,
                      @Value("${rag.top-k:4}") int defaultTopK,
                      @Value("${rag.max-document-chars:200000}") int maxDocumentChars,
                      @Value("${rag.max-chunks:5000}") int maxChunks) {
        this.embedder = embedder;
        this.store = store;
        this.chat = chat;
        this.defaultModel = defaultModel;
        this.docsRoot = Path.of(docsRoot);
        this.chunker = new Chunker(chunkSize, chunkOverlap);
        this.defaultTopK = defaultTopK;
        this.maxDocumentChars = maxDocumentChars;
        this.maxChunks = maxChunks;
    }

    /** Indexes README.md, docs/*.md and docs/takeaways/*.md, replacing any earlier copy of them. */
    public IndexResult indexProjectDocs() {
        long start = System.nanoTime();
        List<Path> files = projectDocs();
        if (files.isEmpty()) {
            throw new IllegalArgumentException("No README.md under " + docsRoot.toAbsolutePath().normalize()
                    + ". Run the app from the project folder, or set rag.docs-root.");
        }
        synchronized (this) {
            new ArrayList<>(documents.values()).stream().filter(d -> d.source().equals(PROJECT_DOCS))
                    .forEach(d -> remove(d.id()));
        }
        int chunks = 0;
        List<String> names = new ArrayList<>();
        for (Path file : files) {
            String name = docsRoot.relativize(file).toString().replace('\\', '/');
            chunks += add(name, read(file), PROJECT_DOCS).chunks();
            names.add(name);
        }
        double seconds = AiTrace.secondsValue(System.nanoTime() - start);
        AiTrace.log.info("indexed {} file(s) into {} chunk(s) in {} s", names.size(), chunks, seconds);
        return new IndexResult(names.size(), chunks, seconds, names);
    }

    public DocumentView add(String title, String text, String source) {
        if (title == null || title.isBlank()) throw new IllegalArgumentException("'title' must not be empty");
        if (text == null || text.isBlank()) throw new IllegalArgumentException("'text' must not be empty");
        if (text.length() > maxDocumentChars) {
            throw new IllegalArgumentException("'text' is " + text.length() + " characters; the limit is "
                    + maxDocumentChars + " (rag.max-document-chars)");
        }
        List<Chunker.Chunk> chunks = chunker.chunk(title.strip(), text);
        if (store.size() + chunks.size() > maxChunks) {
            throw new IllegalArgumentException("The store would hold more than " + maxChunks
                    + " chunks (rag.max-chunks). Delete some documents first.");
        }
        // The section path goes into the embedded text too: "README.md > Configuration" helps find the chunk.
        List<float[]> vectors = embedder.embedDocuments(chunks.stream().map(c -> c.section() + "\n\n" + c.text()).toList());
        String id = UUID.randomUUID().toString().substring(0, 8);
        List<VectorStore.Entry> entries = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            entries.add(new VectorStore.Entry(id, title.strip(), chunks.get(i).section(), chunks.get(i).text(), vectors.get(i)));
        }
        store.add(embedder.model(), entries);
        DocumentView view = new DocumentView(id, title.strip(), source, chunks.size(), text.length(), Instant.now());
        synchronized (this) {
            documents.put(id, view);
        }
        AiTrace.log.info("document {} '{}': {} chunk(s)", id, view.title(), chunks.size());
        return view;
    }

    public synchronized List<DocumentView> documents() {
        return List.copyOf(documents.values());
    }

    public synchronized void remove(String id) {
        if (documents.remove(id) == null) throw new DocumentNotFoundException(id);
        store.removeDocument(id);
    }

    public synchronized int removeAll() {
        int n = documents.size();
        documents.clear();
        store.clear();
        return n;
    }

    public SearchResponse search(SearchRequest request) {
        String query = require(request == null ? null : request.query(), "query");
        return new SearchResponse(query, embedder.model(), retrieve(query, topK(request.topK())));
    }

    public AskResponse ask(AskRequest request) {
        long start = System.nanoTime();
        String question = require(request == null ? null : request.question(), "question");
        int topK = topK(request.topK());
        String model = request.model() == null || request.model().isBlank() ? defaultModel : request.model().strip();
        List<Source> sources = retrieve(question, topK);

        StringBuilder prompt = new StringBuilder("Sources:\n\n");
        for (Source s : sources) prompt.append('[').append(s.n()).append("] ").append(s.section()).append('\n').append(s.text()).append("\n\n");
        prompt.append("Question: ").append(question);
        // Temperature 0: the answer should follow the sources, not vary from run to run.
        OpenAiCompatClient.Reply reply = chat.chat(model, SYSTEM_PROMPT,
                List.of(Map.of("role", "user", "content", prompt.toString())), List.of(), ModelOptions.temperature(0), null);
        String answer = reply.message().content() == null ? "" : reply.message().content().strip();
        return new AskResponse(question, model, answer, citations(answer, sources.size()), sources,
                TokenUsage.NONE.plus(reply.usage()), AiTrace.secondsValue(System.nanoTime() - start));
    }

    /** Embeds each text as it is and compares every pair: a way to see what "close in meaning" means. */
    public EmbeddingsResponse similarities(EmbeddingsRequest request) {
        List<String> texts = request == null || request.texts() == null ? List.of() : request.texts();
        if (texts.size() < 2 || texts.size() > 20 || texts.stream().anyMatch(t -> t == null || t.isBlank())) {
            throw new IllegalArgumentException("'texts': 2 to 20 non-empty texts");
        }
        List<float[]> vectors = embedder.embedRaw(texts);
        List<VectorView> views = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            float[] v = vectors.get(i);
            List<Double> first = new ArrayList<>();
            for (int j = 0; j < Math.min(5, v.length); j++) first.add(round(v[j], 4));
            views.add(new VectorView(texts.get(i), v.length, first));
        }
        List<Similarity> pairs = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            for (int j = i + 1; j < texts.size(); j++) {
                pairs.add(new Similarity(texts.get(i), texts.get(j), round(InMemoryVectorStore.dot(
                        InMemoryVectorStore.normalize(vectors.get(i)), InMemoryVectorStore.normalize(vectors.get(j))), 3)));
            }
        }
        pairs.sort(Comparator.comparingDouble(Similarity::score).reversed());
        return new EmbeddingsResponse(embedder.model(), views, pairs);
    }

    private List<Source> retrieve(String query, int topK) {
        if (store.size() == 0) {
            throw new IllegalArgumentException("No documents yet: POST /api/rag/index-docs to index this project's docs, "
                    + "or POST /api/rag/documents to add your own.");
        }
        List<VectorStore.Match> matches = store.search(embedder.embedQuery(query), topK);
        List<Source> sources = new ArrayList<>();
        for (VectorStore.Match m : matches) {
            sources.add(new Source(sources.size() + 1, m.entry().documentTitle(), m.entry().section(), round(m.score(), 3),
                    m.entry().text()));
        }
        AiTrace.log.info("retrieved {}", sources.stream().map(s -> s.section() + " (" + s.score() + ")").toList());
        return sources;
    }

    /** The [n] numbers in the answer that name a real source, in order of first mention. */
    static List<Integer> citations(String answer, int sourceCount) {
        Set<Integer> found = new LinkedHashSet<>();
        Matcher m = CITATION.matcher(answer);
        while (m.find()) {
            int n = Integer.parseInt(m.group(1));
            if (n >= 1 && n <= sourceCount) found.add(n);
        }
        return List.copyOf(found);
    }

    private int topK(Integer requested) {
        int k = requested == null ? defaultTopK : requested;
        if (k < 1 || k > 20) throw new IllegalArgumentException("'topK' must be 1 to 20");
        return k;
    }

    private static String require(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("'" + field + "' must not be empty");
        return value.strip();
    }

    private List<Path> projectDocs() {
        if (!Files.isRegularFile(docsRoot.resolve("README.md"))) return List.of();
        List<Path> files = new ArrayList<>(List.of(docsRoot.resolve("README.md")));
        for (String dir : List.of("docs", "docs/takeaways")) {
            Path d = docsRoot.resolve(dir);
            if (!Files.isDirectory(d)) continue;
            try (Stream<Path> s = Files.list(d)) {
                s.filter(p -> p.toString().endsWith(".md")).sorted().forEach(files::add);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return files;
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static double round(double value, int places) {
        double scale = Math.pow(10, places);
        return Math.round(value * scale) / scale;
    }
}
