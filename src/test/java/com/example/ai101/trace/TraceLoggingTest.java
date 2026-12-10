package com.example.ai101.trace;

import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.openaicompat.LocalChatService;
import com.example.ai101.openaicompat.LocalController;
import com.example.ai101.openaicompat.OpenAiCompatApi.LocalAnswer;
import com.example.ai101.openaicompat.OpenAiCompatApi.TokenUsage;
import com.example.ai101.openaicompat.OpenAiCompatClient;
import com.example.ai101.tools.CalculatorTool;
import com.example.ai101.tools.CurrentTimeTool;
import com.example.ai101.TestStores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The model traffic log shows each step of the workflow. Fake model server, no network. */
@ExtendWith(OutputCaptureExtension.class)
class TraceLoggingTest {


    /** Unit tests run without Spring Boot's logging setup, so turn on DEBUG the way application.properties does. */
    @org.junit.jupiter.api.BeforeEach
    void enableDebugTrace() {
        ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("ai.trace"))
                .setLevel(ch.qos.logback.classic.Level.DEBUG);
    }

    @Test
    void toolLoopLogsEveryStepWithTokensAndJson(CapturedOutput output) {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test/v1");
        MockRestServiceServer ollama = MockRestServiceServer.bindTo(builder).build();
        var service = new LocalChatService(new OpenAiCompatClient(builder.build()),
                List.of(new CalculatorTool(), new CurrentTimeTool()), TestStores.ollama(), "llama3.1:8b", 10);

        ollama.expect(requestTo("http://ollama.test/v1/chat/completions")).andRespond(withSuccess("""
                {"choices":[{"message":{"role":"assistant","content":"","reasoning":"I should use the calculator.",
                  "tool_calls":[{"id":"c1","type":"function","function":{"name":"calculate","arguments":"{\\"expression\\":\\"6 * 7\\"}"}}]}}],
                 "usage":{"prompt_tokens":210,"completion_tokens":18,"total_tokens":228}}
                """, MediaType.APPLICATION_JSON));
        ollama.expect(requestTo("http://ollama.test/v1/chat/completions")).andRespond(withSuccess("""
                {"choices":[{"message":{"role":"assistant","content":"6 * 7 = 42"}}],
                 "usage":{"prompt_tokens":245,"completion_tokens":9,"total_tokens":254}}
                """, MediaType.APPLICATION_JSON));

        service.ask(ChatRequest.of("What is 6 * 7?", null), true);

        String log = output.getAll();
        assertTrue(log.contains("user: \"What is 6 * 7?\""), log);
        assertTrue(log.contains("round 1"), log);
        assertTrue(log.contains("→ openai-compatible llama3.1:8b: 1 message(s), 2 tool(s)"), log);
        assertTrue(log.contains("← openai-compatible llama3.1:8b: tool call(s) [calculate {\"expression\":\"6 * 7\"}], "
                + "after thinking \"I should use the calculator.\" (tokens in 210 / out 18"), log);
        assertTrue(log.contains("tool calculate {expression=6 * 7} → 42"), log);
        assertTrue(log.contains("round 2"), log);
        assertTrue(log.contains("→ openai-compatible llama3.1:8b: 3 message(s)"), log);
        assertTrue(log.contains("← openai-compatible llama3.1:8b: answer \"6 * 7 = 42\" (tokens in 245 / out 9"), log);
        // DEBUG level: the full JSON both ways.
        assertTrue(log.contains("openai-compatible request JSON:"), log);
        assertTrue(log.contains("openai-compatible response JSON:"), log);
        assertTrue(log.contains("\"prompt_tokens\""), log);
    }

    @Test
    void eachRequestGetsAnIdAndASummaryLine(CapturedOutput output) throws Exception {
        LocalChatService llama = mock(LocalChatService.class);
        String[] idDuringRequest = new String[1];
        when(llama.ask(any(), org.mockito.ArgumentMatchers.anyBoolean())).thenAnswer(inv -> {
            idDuringRequest[0] = MDC.get("reqId");
            AiTrace.modelCall();
            return new LocalAnswer("llama3.1:8b", "hi", null, List.of(), TokenUsage.NONE, 0.1, "c1");
        });
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new LocalController(llama, TestStores.ollama()))
                .addFilters(new RequestTraceFilter())
                .build();

        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isOk());

        assertNotNull(idDuringRequest[0]);
        assertTrue(idDuringRequest[0].matches("req-[0-9a-f]{4}"), idDuringRequest[0]);
        assertNull(MDC.get("reqId"), "id must be cleared after the request");
        assertTrue(output.getAll().contains("→ POST /api/chat"), output.getAll());
        assertTrue(output.getAll().contains("← 200 in "), output.getAll());
        assertTrue(output.getAll().contains("1 model call(s), 0 tool call(s)"), output.getAll());
    }
}
