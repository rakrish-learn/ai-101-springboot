package com.example.ai101.openaicompat;

import com.example.ai101.ollama.ModelMemoryGuard;
import com.example.ai101.openaicompat.CompareApi.CompareRequest;
import com.example.ai101.openaicompat.CompareApi.CompareResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** POST /api/compare: the standard API for the answers, Ollama's own only to see what is loaded. */
class CompareTest {

    private final RestClient.Builder ollamaBuilder = RestClient.builder().baseUrl("http://ollama.test");
    private final MockRestServiceServer ollama = MockRestServiceServer.bindTo(ollamaBuilder).build();
    private final RestClient.Builder v1Builder = RestClient.builder().baseUrl("http://ollama.test/v1");
    private final MockRestServiceServer v1 = MockRestServiceServer.bindTo(v1Builder).build();
    private final Comparer comparer = new Comparer(new OpenAiCompatClient(v1Builder.build()),
            new ModelMemoryGuard(ollamaBuilder.build(), 2));

    private static final String ONLY_8B_LOADED = """
            {"models":[{"name":"llama3.1:8b","size":9200000000,"expires_at":"2026-12-09T10:05:00Z"}]}""";

    @Test
    void comparesModelsAndKeepsGoingWhenOneFails() {
        ollama.expect(requestTo("http://ollama.test/api/ps")).andRespond(withSuccess(ONLY_8B_LOADED, MediaType.APPLICATION_JSON));
        ollama.expect(requestTo("http://ollama.test/api/ps")).andRespond(withSuccess(ONLY_8B_LOADED, MediaType.APPLICATION_JSON));
        v1.expect(requestTo("http://ollama.test/v1/chat/completions"))
                .andExpect(jsonPath("$.model").value("llama3.2:1b"))
                .andExpect(jsonPath("$.reasoning_effort").value("none"))
                .andExpect(jsonPath("$.temperature").value(0.0))
                .andExpect(jsonPath("$.max_tokens").value(1500))
                .andRespond(withSuccess("""
                        {"choices":[{"message":{"role":"assistant","content":" 5 cents. "}}],
                         "usage":{"prompt_tokens":40,"completion_tokens":5,"total_tokens":45}}""", MediaType.APPLICATION_JSON));
        v1.expect(requestTo("http://ollama.test/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"message\":\"model \\\"nope\\\" not found\"}}"));

        CompareResponse r = comparer.compare(new CompareRequest("Bat and ball?", List.of("llama3.2:1b", "nope"),
                null, "none", null));

        var first = r.results().get(0);
        assertEquals("5 cents.", first.reply());
        assertEquals(40, first.promptTokens());
        assertEquals(5, first.completionTokens());
        assertNotNull(first.seconds());
        assertTrue(first.includedLoading());                    // 1b wasn't loaded yet
        assertTrue(r.results().get(1).error().contains("ollama pull nope"), r.results().get(1).error());
        ollama.verify();
        v1.verify();
    }

    @Test
    void comparesAtMostTheLoadedModelsLimit() {
        assertThrows(IllegalArgumentException.class, () -> comparer.compare(
                new CompareRequest("Hi", List.of("a", "b", "c"), null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> comparer.compare(
                new CompareRequest("Hi", List.of(), null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> comparer.compare(
                new CompareRequest("Hi", List.of("a"), null, "extreme", null)));
        assertThrows(IllegalArgumentException.class, () -> comparer.compare(
                new CompareRequest("Hi", List.of("a"), null, null, 0)));
        ollama.verify();   // nothing was called
        v1.verify();
    }
}
