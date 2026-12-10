package com.example.ai101.openaicompat;

import com.example.ai101.api.ApiExceptionHandler;
import com.example.ai101.extract.ExtractController;
import com.example.ai101.extract.ExtractionTasks;
import com.example.ai101.extract.Extractor;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/extract against a fake OpenAI-compatible server: what "response_format" each mode sends, and the HTTP results. */
class LocalExtractTest {

    private static final String VALID_REVIEW = """
            {"sentiment":"mixed","rating":3,"pros":["screen"],"cons":["heat"],"summary":"Nice but hot."}""";

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test/v1");
    private final MockRestServiceServer ollama = MockRestServiceServer.bindTo(builder).build();
    private final ExtractionTasks tasks = new ExtractionTasks();
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
                    new ExtractController(tasks),
                    new LocalExtractController(new Extractor(tasks, 2),
                            new OpenAiCompatStructuredModel(new OpenAiCompatClient(builder.build()), "llama3.1:8b")))
            .setControllerAdvice(new ApiExceptionHandler()).build();

    private void expectReply(String formatPath, Object formatValue, String content) {
        var expectation = ollama.expect(requestTo("http://ollama.test/v1/chat/completions"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers
                        .jsonPath("$.temperature").value(0.0));
        if (formatValue == null) {
            expectation.andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath(formatPath).doesNotExist());
        } else {
            expectation.andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath(formatPath).value(formatValue));
        }
        String body = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(
                java.util.Map.of("choices", java.util.List.of(java.util.Map.of("message",
                        java.util.Map.of("role", "assistant", "content", content)))));
        expectation.andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private org.springframework.test.web.servlet.ResultActions extract(String mode) throws Exception {
        return mvc.perform(post("/api/extract/review").contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\":\"Nice screen, gets hot.\",\"mode\":\"" + mode + "\"}"));
    }

    @Test
    void schemaModeSendsTheSchemaAsResponseFormat() throws Exception {
        expectReply("$.response_format.json_schema.schema.properties.rating.maximum", 5, VALID_REVIEW);
        extract("schema").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rating").value(3))
                .andExpect(jsonPath("$.attempts.length()").value(1));
        ollama.verify();
    }

    @Test
    void jsonModeSendsJsonObjectAndPromptModeSendsNoResponseFormat() throws Exception {
        expectReply("$.response_format.type", "json_object", VALID_REVIEW);
        expectReply("$.response_format", null, VALID_REVIEW);
        extract("json").andExpect(status().isOk());
        extract("prompt").andExpect(status().isOk());
        ollama.verify();
    }

    @Test
    void noValidAnswerGives422WithTheAttempts() throws Exception {
        expectReply("$.response_format", null, "I think it is mixed.");
        expectReply("$.response_format", null, "Mixed, 3 stars.");
        extract("prompt").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.attempts.length()").value(2))
                .andExpect(jsonPath("$.attempts[1].reply").value("Mixed, 3 stars."));
        ollama.verify();
    }

    @Test
    void listsTasksAndRejectsBadRequests() throws Exception {
        mvc.perform(get("/api/extract")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
        mvc.perform(post("/api/extract/horoscope").contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"x\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/extract/review").contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"\"}"))
                .andExpect(status().isBadRequest());
    }
}
