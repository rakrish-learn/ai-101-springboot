package com.example.ai101.ollama.lab;

import com.example.ai101.claude.ClaudeTokenCounter;
import com.example.ai101.ollama.lab.LabApi.*;
import com.example.ai101.ollama.OllamaClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** The lab experiments against a fake Ollama (and a mocked Claude counter): no model, no network. */
class LabTest {

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test");
    private final MockRestServiceServer ollama = MockRestServiceServer.bindTo(builder).build();
    private final ClaudeTokenCounter claude = mock(ClaudeTokenCounter.class);
    private final Random secret4417 = new Random() {
        @Override public int nextInt(int bound) { return 3417; }   // 1000 + 3417 = 4417
    };
    private final Lab lab = new Lab(new OllamaClient(builder.build(), "llama3.1:8b"), claude, secret4417);

    private void respond(String path, String json) {
        ollama.expect(requestTo("http://ollama.test" + path)).andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    @Test
    void countsTokensForLlamaWithoutTheHiddenStartTokenAndForClaude() {
        ollama.expect(requestTo("http://ollama.test/api/generate"))
                .andExpect(jsonPath("$.raw").value(true))
                .andExpect(jsonPath("$.options.num_predict").value(1))
                .andRespond(withSuccess("{\"prompt_eval_count\":9,\"eval_count\":1}", MediaType.APPLICATION_JSON));
        when(claude.model()).thenReturn("claude-haiku-5-5");
        when(claude.count("Hello world, how are you today?")).thenReturn(15L);

        TokensResponse r = lab.tokens(new TokensRequest("Hello world, how are you today?", null));

        assertEquals(8, r.llama().tokens());          // 9 read, minus the hidden start-of-text token
        assertEquals(15, r.claude().tokens());
        assertEquals(31, r.characters());
        assertEquals(6, r.words());
        ollama.verify();
    }

    @Test
    void aMissingClaudeKeyDoesNotSpoilTheLlamaCount() {
        respond("/api/generate", "{\"prompt_eval_count\":3}");
        respond("/api/generate", "{\"prompt_eval_count\":3}");      // for the second request below
        when(claude.count(anyString())).thenThrow(new IllegalStateException("no API key"));

        TokensResponse r = lab.tokens(new TokensRequest("Hello world", true));
        assertEquals(2, r.llama().tokens());
        assertNull(r.claude().tokens());
        assertTrue(r.claude().error().contains("no API key"));

        assertNull(lab.tokens(new TokensRequest("Hello world", false)).claude());   // not asked for
        verify(claude, times(1)).count(anyString());
    }

    @Test
    void showsEveryTokenWithItsCandidatesAsPercentages() {
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.logprobs").value(true))
                .andExpect(jsonPath("$.top_logprobs").value(3))
                .andExpect(jsonPath("$.options.temperature").value(0.0))
                .andExpect(jsonPath("$.options.num_predict").value(30))
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"Paris."},
                         "logprobs":[
                           {"token":"Paris","logprob":-0.8908,"top_logprobs":[
                              {"token":"Paris","logprob":-0.8908},{"token":"The","logprob":-0.9634},{"token":"...","logprob":-1.585}]},
                           {"token":".","logprob":-0.1092,"top_logprobs":[{"token":".","logprob":-0.1092}]}]}
                        """, MediaType.APPLICATION_JSON));

        NextTokensResponse r = lab.nextTokens(new NextTokensRequest("The capital of France is", 3, null, null));

        assertEquals("Paris.", r.reply());
        assertEquals(2, r.tokens().size());
        assertEquals(41.0, r.tokens().get(0).probability());          // e^-0.8908 = 0.410
        assertEquals("The", r.tokens().get(0).candidates().get(1).token());
        assertEquals(38.2, r.tokens().get(0).candidates().get(1).probability());
        assertEquals("Paris", r.leastSure().get(0).token());          // the least sure step comes first
    }

    @Test
    void runsEachTemperatureTheGivenNumberOfTimes() {
        for (String answer : List.of("Blue", "Blue", "Blue", "Teal")) {
            respond("/api/chat", "{\"message\":{\"role\":\"assistant\",\"content\":\"" + answer + "\"}}");
        }
        TemperatureResponse r = lab.temperature(new TemperatureRequest("A colour?", 2, List.of(0.0, 1.5), null));

        assertEquals(1, r.results().get(0).distinctAnswers());
        assertEquals(2, r.results().get(1).distinctAnswers());
        assertEquals(List.of("Blue", "Teal"), r.results().get(1).answers());
        ollama.verify();
    }

    @Test
    void aTooSmallContextWindowSilentlyCutsTheSecret() {
        respond("/api/generate", "{\"prompt_eval_count\":4294}");                       // the whole text: 4293 tokens
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.options.num_ctx").value(2048))
                .andExpect(jsonPath("$.messages[0].content").value(org.hamcrest.Matchers.startsWith(
                        "Remember this: the secret code is 4417.")))
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"1"},"prompt_eval_count":1026}
                        """, MediaType.APPLICATION_JSON));

        ContextResponse r = lab.context(new ContextRequest(300, 2048));

        assertEquals("4417", r.secret());
        assertEquals(4293, r.textTokens());
        assertEquals(1026, r.tokensRead());
        assertTrue(r.cutOff());
        assertFalse(r.found());
        assertTrue(r.explanation().contains("silently dropped the start"));
    }

    @Test
    void describesTheModelFileAndMeasuresSpeed() {
        respond("/api/show", """
                {"details":{"family":"llama","parameter_size":"8.0B","quantization_level":"Q4_K_M"},
                 "model_info":{"general.architecture":"llama","general.parameter_count":8030261312,
                   "general.license":"llama3.1","llama.context_length":131072,"llama.vocab_size":128256,
                   "llama.block_count":32,"llama.embedding_length":4096},
                 "capabilities":["completion","tools"]}""");
        ollama.expect(requestTo("http://ollama.test/api/tags")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"models\":[{\"name\":\"llama3.1:8b\",\"size\":4920753328}]}", MediaType.APPLICATION_JSON));
        respond("/api/generate", """
                {"prompt_eval_count":17,"prompt_eval_duration":100000000,"eval_count":40,"eval_duration":1000000000}""");

        ModelResponse m = lab.model();

        assertEquals(8030261312L, m.parameters());
        assertEquals("Q4_K_M", m.quantization());
        assertEquals(4.92, m.fileSizeGb());
        assertEquals(4.9, m.bitsPerParameter(), 0.01);       // 4.92 GB * 8 bits / 8.03 B parameters
        assertEquals(16.1, m.sizeAt16BitGb());
        assertEquals(131072, m.maxContextTokens());
        assertEquals(170.0, m.speed().promptTokensPerSecond());
        assertEquals(40.0, m.speed().outputTokensPerSecond());
        assertEquals("llama3.1", m.license());
    }

    @Test
    void rejectsBadInputBeforeAnyCall() {
        assertThrows(IllegalArgumentException.class, () -> lab.tokens(new TokensRequest(" ", null)));
        assertThrows(IllegalArgumentException.class, () -> lab.nextTokens(new NextTokensRequest("x", 50, null, null)));
        assertThrows(IllegalArgumentException.class, () -> lab.temperature(new TemperatureRequest("x", null, List.of(3.0), null)));
        assertThrows(IllegalArgumentException.class, () -> lab.context(new ContextRequest(5, null)));
        assertThrows(IllegalArgumentException.class, () -> lab.context(new ContextRequest(null, 100)));
        ollama.verify();   // nothing was called
    }
}
