package com.example.ai101.trace;

import com.example.ai101.llama.LlamaChatService;
import com.example.ai101.llama.LlamaController;
import com.example.ai101.llama.LlamaToolChatService;
import com.example.ai101.llama.OllamaClient;
import com.example.ai101.tools.CalculatorTool;
import com.example.ai101.tools.CurrentTimeTool;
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

/** The model traffic log shows each step of the workflow. Fake Ollama, no network. */
@ExtendWith(OutputCaptureExtension.class)
class TraceLoggingTest {

    static com.example.ai101.conversation.ConversationStore<java.util.Map<String, Object>> newStore() {
        return new com.example.ai101.conversation.InMemoryConversationStore<>(
                new com.example.ai101.conversation.ConversationLimits(20, java.time.Duration.ofMinutes(30), 1000),
                m -> "user".equals(m.get("role")), java.time.Clock.systemUTC());
    }

    /** Unit tests run without Spring Boot's logging setup, so turn on DEBUG the way application.properties does. */
    @org.junit.jupiter.api.BeforeEach
    void enableDebugTrace() {
        ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("ai.trace"))
                .setLevel(ch.qos.logback.classic.Level.DEBUG);
    }

    @Test
    void toolLoopLogsEveryStepWithTokensAndJson(CapturedOutput output) {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test");
        MockRestServiceServer ollama = MockRestServiceServer.bindTo(builder).build();
        OllamaClient client = new OllamaClient(builder.build(), "llama3.1:8b");
        var service = new LlamaToolChatService(client, List.of(new CalculatorTool(), new CurrentTimeTool()), newStore(), 10);

        ollama.expect(requestTo("http://ollama.test/api/chat")).andRespond(withSuccess("""
                {"message":{"role":"assistant","content":"",
                 "tool_calls":[{"function":{"name":"calculate","arguments":{"expression":"6 * 7"}}}]},
                 "prompt_eval_count":210,"eval_count":18,"total_duration":900000000}
                """, MediaType.APPLICATION_JSON));
        ollama.expect(requestTo("http://ollama.test/api/chat")).andRespond(withSuccess("""
                {"message":{"role":"assistant","content":"6 * 7 = 42"},"prompt_eval_count":245,"prompt_eval_cached_count":210,"eval_count":9}
                """, MediaType.APPLICATION_JSON));

        service.ask("What is 6 * 7?", null);

        String log = output.getAll();
        assertTrue(log.contains("user: \"What is 6 * 7?\""), log);
        assertTrue(log.contains("round 1"), log);
        assertTrue(log.contains("→ ollama llama3.1:8b: 1 message(s), tools ["), log);
        assertTrue(log.contains("← ollama: tool call(s) [calculate {expression=6 * 7}] (tokens in 210 / out 18"), log);
        assertTrue(log.contains("tool calculate {expression=6 * 7} → 42"), log);
        assertTrue(log.contains("round 2"), log);
        assertTrue(log.contains("→ ollama llama3.1:8b: 3 message(s)"), log);
        assertTrue(log.contains("← ollama: answer \"6 * 7 = 42\" (tokens in 245 (210 from cache) / out 9"), log);
        // DEBUG level: the full JSON both ways.
        assertTrue(log.contains("ollama request JSON:"), log);
        assertTrue(log.contains("ollama response JSON:"), log);
        assertTrue(log.contains("\"prompt_eval_count\""), log);
    }

    @Test
    void eachRequestGetsAnIdAndASummaryLine(CapturedOutput output) throws Exception {
        LlamaChatService llama = mock(LlamaChatService.class);
        String[] idDuringRequest = new String[1];
        when(llama.model()).thenReturn("llama3.1:8b");
        when(llama.ask(anyString(), any())).thenAnswer(inv -> {
            idDuringRequest[0] = MDC.get("reqId");
            AiTrace.modelCall();
            return new com.example.ai101.api.ChatAnswer("hi", "c1");
        });
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new LlamaController(llama, mock(LlamaToolChatService.class), newStore()))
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
