package com.example.ai101.ollama;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** The loaded-models limit and the catalog, against a fake Ollama. */
class ModelsTest {

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test");
    private final MockRestServiceServer ollama = MockRestServiceServer.bindTo(builder).build();
    private final RestClient http = builder.build();
    private final ModelMemoryGuard guard = new ModelMemoryGuard(http, 2);

    private static final String TWO_LOADED = """
            {"models":[{"name":"llama3.1:8b","size":9200000000,"expires_at":"2026-12-09T10:05:00Z"},
                       {"name":"qwen3.5:9b","size":11000000000,"expires_at":"2026-12-09T10:02:00Z"}]}""";

    private void ps(String json) {
        ollama.expect(requestTo("http://ollama.test/api/ps")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private void tags(String... names) {
        String models = String.join(",", java.util.Arrays.stream(names).map(n -> "{\"name\":\"" + n + "\"}").toList());
        ollama.expect(requestTo("http://ollama.test/api/tags")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"models\":[" + models + "]}", MediaType.APPLICATION_JSON));
    }

    @Test
    void unloadsTheLeastRecentlyUsedModelToMakeRoom() {
        ps(TWO_LOADED);
        tags("llama3.1:8b", "qwen3.5:9b", "gemma4:e4b");
        ollama.expect(requestTo("http://ollama.test/api/generate"))
                .andExpect(jsonPath("$.model").value("qwen3.5:9b"))      // expires first = used longest ago
                .andExpect(jsonPath("$.keep_alive").value(0))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        guard.beforeCall("gemma4:e4b");
        ollama.verify();
    }

    @Test
    void unloadsNothingForAModelThatIsNotInstalled() {
        ps(TWO_LOADED);
        tags("llama3.1:8b", "qwen3.5:9b");
        guard.beforeCall("no-such-model:1b");     // the call itself will fail with a 400 and the fix
        ollama.verify();                          // no unload request
    }

    @Test
    void unloadsNothingWhenTheModelIsLoadedOrThereIsRoom() {
        ps(TWO_LOADED);                                                              // 1st call
        ps("{\"models\":[{\"name\":\"gemma4:latest\",\"size\":1,\"expires_at\":\"x\"}]}");    // 2nd
        ps("{\"models\":[{\"name\":\"gemma4:latest\",\"size\":1,\"expires_at\":\"x\"},"       // 3rd
                + "{\"name\":\"llama3.1:8b\",\"size\":1,\"expires_at\":\"y\"}]}");
        guard.beforeCall("llama3.1:8b");          // already loaded
        guard.beforeCall("llama3.2:1b");          // 1 of 2: room
        guard.beforeCall("gemma4");               // the same as gemma4:latest
        ollama.verify();                          // no unload requests
    }

    @Test
    void describesAModelFromOllamasDetails() throws Exception {
        var show = JsonMapper.builder().build().readTree("""
                {"details":{"family":"qwen35","parameter_size":"9.7B","quantization_level":"Q4_K_M"},
                 "model_info":{"general.architecture":"qwen35","general.parameter_count":9650000000,
                   "qwen35.context_length":262144},
                 "license":"\\n  Apache License\\n  Version 2.0 ...",
                 "capabilities":["completion","tools","thinking","vision"],
                 "thinking":{"values":[true,false],"default":true}}""");
        var info = ModelCatalog.describe("qwen3.5:9b", 6_600_000_000L, show,
                new ModelMemoryGuard.Loaded("qwen3.5:9b", 11_000_000_000L, "x"));

        assertEquals(6.6, info.fileSizeGb());
        assertEquals(262144, info.maxContextTokens());
        assertEquals(List.of(true, false), info.thinkingValues());
        assertEquals("Apache License", info.license());        // no short name: the first line of the text
        assertTrue(info.canChat());
        assertTrue(info.loaded());
        assertEquals(11.0, info.memoryGb());
    }
}
