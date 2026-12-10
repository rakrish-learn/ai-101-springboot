package com.example.ai101.rag;

import com.example.ai101.api.ApiExceptionHandler;
import com.example.ai101.openaicompat.OpenAiCompatClient;
import com.example.ai101.openaicompat.OpenAiCompatEmbedder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** RAG against a fake OpenAI-compatible server: what is embedded, what the chat model is sent, and the results. */
class RagServiceTest {

    private static final String EMBED = "http://ollama.test/v1/embeddings";
    private static final String CHAT = "http://ollama.test/v1/chat/completions";

    @TempDir
    Path root;

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test/v1");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final OpenAiCompatClient client = new OpenAiCompatClient(builder.build());

    private RagService service() {
        return new RagService(new OpenAiCompatEmbedder(client, "nomic-embed-text", "search_query:", "search_document:"),
                new InMemoryVectorStore(), client, "llama3.1:8b", root.toString(), 1200, 200, 4, 200_000, 5000);
    }

    /** A fake embeddings response: one vector per input. */
    private static String vectors(float[]... vs) {
        StringBuilder data = new StringBuilder();
        for (int i = 0; i < vs.length; i++) {
            if (i > 0) data.append(',');
            data.append("{\"index\":").append(i).append(",\"embedding\":[");
            for (int j = 0; j < vs[i].length; j++) data.append(j > 0 ? "," : "").append(vs[i][j]);
            data.append("]}");
        }
        return "{\"data\":[" + data + "],\"usage\":{\"prompt_tokens\":12}}";
    }

    /** Expectations must all be set before the first request, so indexing is split in two. */
    private void expectTwoChunks() {
        server.expect(requestTo(EMBED))
                .andExpect(jsonPath("$.model").value("nomic-embed-text"))
                .andExpect(jsonPath("$.input[0]").value(startsWith("search_document: memory.md > Limit")))
                .andRespond(withSuccess(vectors(new float[]{1, 0}, new float[]{0, 1}), MediaType.APPLICATION_JSON));
    }

    private static void indexTwoChunks(RagService rag) {
        rag.add("memory.md", """
                ## Limit
                At most 2 models are loaded at once.

                ## Cost
                Claude costs about $0.004 per request at worst.""", "api");
    }

    @Test
    void searchEmbedsTheQueryWithItsPrefixAndRanksByMeaning() {
        RagService rag = service();
        expectTwoChunks();
        server.expect(requestTo(EMBED))
                .andExpect(jsonPath("$.input[0]").value("search_query: How many models fit?"))
                .andRespond(withSuccess(vectors(new float[]{0.9f, 0.1f}), MediaType.APPLICATION_JSON));
        indexTwoChunks(rag);

        var r = rag.search(new RagApi.SearchRequest("How many models fit?", 2));

        assertEquals("memory.md > Limit", r.sources().get(0).section());
        assertEquals(1, r.sources().get(0).n());
        assertTrue(r.sources().get(0).score() > r.sources().get(1).score());
        server.verify();
    }

    @Test
    void askSendsTheNumberedSourcesAndReadsTheCitations() {
        RagService rag = service();
        expectTwoChunks();
        server.expect(requestTo(EMBED)).andRespond(withSuccess(vectors(new float[]{0.2f, 0.9f}), MediaType.APPLICATION_JSON));
        server.expect(requestTo(CHAT))
                .andExpect(jsonPath("$.model").value("llama3.2:1b"))
                .andExpect(jsonPath("$.temperature").value(0.0))
                .andExpect(jsonPath("$.messages[0].content").value(containsString("using only the numbered sources")))
                .andExpect(jsonPath("$.messages[1].content").value(allOf(
                        startsWith("Sources:\n\n[1] memory.md > Cost\nClaude costs"),
                        containsString("[2] memory.md > Limit\nAt most 2 models"),
                        endsWith("Question: What does Claude cost?"))))
                .andRespond(withSuccess("""
                        {"choices":[{"message":{"role":"assistant","content":"About $0.004 per request [1]. See also [7]."}}],
                         "usage":{"prompt_tokens":120,"completion_tokens":12,"total_tokens":132}}""", MediaType.APPLICATION_JSON));
        indexTwoChunks(rag);

        var a = rag.ask(new RagApi.AskRequest("What does Claude cost?", 2, "llama3.2:1b"));

        assertEquals("About $0.004 per request [1]. See also [7].", a.answer());
        assertEquals(List.of(1), a.citations());             // [7] isn't a source
        assertEquals(2, a.sources().size());
        assertEquals(120, a.usage().promptTokens());
        server.verify();
    }

    @Test
    void indexesTheProjectDocsAndReplacesThemOnTheNextRun() throws Exception {
        Files.writeString(root.resolve("README.md"), "# App\nHello.");
        Files.createDirectories(root.resolve("docs/takeaways"));
        Files.writeString(root.resolve("docs/ROADMAP.md"), "# Roadmap\nSteps.");
        Files.writeString(root.resolve("docs/takeaways/01.md"), "# One\nMemory.");
        Files.writeString(root.resolve("docs/notes.txt"), "not markdown");
        RagService rag = service();
        for (int run = 0; run < 2; run++) {
            for (int file = 0; file < 3; file++) {
                server.expect(requestTo(EMBED)).andRespond(withSuccess(vectors(new float[]{1, 0}), MediaType.APPLICATION_JSON));
            }
        }

        var first = rag.indexProjectDocs();
        var second = rag.indexProjectDocs();

        assertEquals(List.of("README.md", "docs/ROADMAP.md", "docs/takeaways/01.md"), first.files());
        assertEquals(3, second.documents());
        assertEquals(3, rag.documents().size());               // replaced, not doubled
        server.verify();
    }

    @Test
    void httpErrors() throws Exception {
        RagService rag = service();
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new RagController(rag))
                .setControllerAdvice(new ApiExceptionHandler()).build();
        var json = MediaType.APPLICATION_JSON;

        mvc.perform(post("/api/rag/ask").contentType(json).content("{\"question\":\"Hi?\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.error")
                        .value(containsString("POST /api/rag/index-docs")));
        mvc.perform(post("/api/rag/ask").contentType(json).content("{\"question\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/rag/search").contentType(json).content("{\"query\":\"x\",\"topK\":21}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/rag/documents").contentType(json).content("{\"title\":\"t\",\"text\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/lab/embeddings").contentType(json).content("{\"texts\":[\"only one\"]}")).andExpect(status().isBadRequest());
        mvc.perform(delete("/api/rag/documents/nope")).andExpect(status().isNotFound());
        mvc.perform(get("/api/rag/documents")).andExpect(status().isOk());
        server.verify();   // no model was called
    }

    @Test
    void embeddingsLabComparesEveryPair() {
        server.expect(requestTo(EMBED))
                .andExpect(jsonPath("$.input[0]").value("cat"))   // as typed: no prefix
                .andRespond(withSuccess(vectors(new float[]{1, 0}, new float[]{0.9f, 0.3f}, new float[]{0, 1}),
                        MediaType.APPLICATION_JSON));

        var r = service().similarities(new RagApi.EmbeddingsRequest(List.of("cat", "kitten", "invoice")));

        assertEquals(3, r.similarities().size());
        assertEquals("cat", r.similarities().get(0).a());
        assertEquals("kitten", r.similarities().get(0).b());
        assertEquals(2, r.vectors().get(0).dimensions());
        server.verify();
    }
}
