package com.example.ai101.ollama;

import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.tools.CalculatorTool;
import com.example.ai101.tools.CurrentTimeTool;
import com.example.ai101.api.ToolAnswer;
import org.junit.jupiter.api.BeforeEach;
import com.example.ai101.TestStores;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Runs the Llama tool loop against a fake Ollama server - no model, no network. */
class OllamaToolChatServiceTest {


    private MockRestServiceServer ollama;
    private OllamaToolChatService service;
    private OllamaChatService plainService;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test");
        ollama = MockRestServiceServer.bindTo(builder).build();
        OllamaClient client = new OllamaClient(builder.build(), "llama3.1:8b");
        service = new OllamaToolChatService(client, List.of(new CalculatorTool(), new CurrentTimeTool()), TestStores.ollama(), 10);
        plainService = new OllamaChatService(client, TestStores.ollama());
    }

    @Test
    void runsRequestedToolAndSendsResultBack() {
        // Round 1: tools are offered, the model asks for the calculator.
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.model").value("llama3.1:8b"))
                .andExpect(jsonPath("$.stream").value(false))
                .andExpect(jsonPath("$.tools.length()").value(2))
                .andExpect(jsonPath("$.tools[*].function.name").value(org.hamcrest.Matchers.hasItem("calculate")))
                .andRespond(withSuccess("""
                        {"model":"llama3.1:8b","done":true,"message":{"role":"assistant","content":"",
                         "tool_calls":[{"function":{"name":"calculate","arguments":{"expression":"6 * 7"}}}]}}
                        """, MediaType.APPLICATION_JSON));
        // Round 2: history now holds the assistant tool call + the tool result; the model answers.
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.messages.length()").value(3))
                .andExpect(jsonPath("$.messages[1].tool_calls[0].function.name").value("calculate"))
                .andExpect(jsonPath("$.messages[2].role").value("tool"))
                .andExpect(jsonPath("$.messages[2].tool_name").value("calculate"))
                .andExpect(jsonPath("$.messages[2].content").value("42"))
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"6 * 7 = 42"},"done":true}
                        """, MediaType.APPLICATION_JSON));

        ToolAnswer answer = service.ask(ChatRequest.of("What is 6 * 7?", null));

        assertEquals("6 * 7 = 42", answer.text());
        assertEquals(1, answer.toolCalls().size());
        assertEquals("calculate", answer.toolCalls().get(0).name());
        assertEquals("42", answer.toolCalls().get(0).output());
        assertFalse(answer.toolCalls().get(0).error());
        ollama.verify();
    }

    @Test
    void toolErrorsAndUnknownToolsGoBackToTheModel() {
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"","tool_calls":[
                          {"function":{"name":"calculate","arguments":{"expression":"1 / 0"}}},
                          {"function":{"name":"launch_rocket","arguments":{}}}]}}
                        """, MediaType.APPLICATION_JSON));
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.messages[2].content").value(org.hamcrest.Matchers.startsWith("Error: ")))
                .andExpect(jsonPath("$.messages[3].content").value("Error: Unknown tool: launch_rocket"))
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"Sorry, I can't do that."}}
                        """, MediaType.APPLICATION_JSON));

        ToolAnswer answer = service.ask(ChatRequest.of("Divide by zero and launch a rocket", null));

        assertEquals(2, answer.toolCalls().size());
        assertTrue(answer.toolCalls().stream().allMatch(c -> c.error()));
        ollama.verify();
    }

    @Test
    void stopsAModelThatNeverStopsAskingForTools() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test");
        MockRestServiceServer stuckOllama = MockRestServiceServer.bindTo(builder).build();
        var limited = new OllamaToolChatService(new OllamaClient(builder.build(), "llama3.1:8b"),
                List.of(new CalculatorTool()), TestStores.ollama(), 2);
        // The model asks for a tool every time. 2 tool rounds + 1 final try = exactly 3 calls, then stop.
        stuckOllama.expect(org.springframework.test.web.client.ExpectedCount.times(3),
                        requestTo("http://ollama.test/api/chat"))
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"",
                         "tool_calls":[{"function":{"name":"calculate","arguments":{"expression":"1 + 1"}}}]}}
                        """, MediaType.APPLICATION_JSON));

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> limited.ask(ChatRequest.of("loop forever", null)));

        assertTrue(e.getMessage().contains("after 2 tool rounds (3 model calls)"), e.getMessage());
        stuckOllama.verify(); // exactly 3 calls, no more
    }

    @Test
    void secondTurnSendsTheWholeConversationSoFar() {
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.messages.length()").value(1))
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"Nice to meet you, Sam."}}
                        """, MediaType.APPLICATION_JSON));
        // Turn 2: the model only "remembers" the name because the app sends turn 1 again.
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.messages.length()").value(3))
                .andExpect(jsonPath("$.messages[0].content").value("My name is Sam."))
                .andExpect(jsonPath("$.messages[1].role").value("assistant"))
                .andExpect(jsonPath("$.messages[1].content").value("Nice to meet you, Sam."))
                .andExpect(jsonPath("$.messages[2].content").value("What is my name?"))
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"Your name is Sam."}}
                        """, MediaType.APPLICATION_JSON));

        var first = plainService.ask(ChatRequest.of("My name is Sam.", null));
        var second = plainService.ask(ChatRequest.of("What is my name?", first.conversationId()));

        assertEquals(first.conversationId(), second.conversationId());
        assertEquals("Your name is Sam.", second.text());
        ollama.verify();
    }

    @Test
    void aFailedTurnIsNotSaved() {
        var store = TestStores.ollama();
        var existing = store.startOrContinue(null, "tools");
        store.save(existing, new java.util.ArrayList<>(List.of(
                java.util.Map.<String, Object>of("role", "user", "content", "Hi"),
                java.util.Map.<String, Object>of("role", "assistant", "content", "Hello!"))));
        store.release(existing);
        var limited = new OllamaToolChatService(
                new OllamaClient(stuckOllamaBuilder(), "llama3.1:8b"), List.of(new CalculatorTool()), store, 0);

        assertThrows(IllegalStateException.class, () -> limited.ask(ChatRequest.of("loop forever", existing.id())));

        // The failed turn left no half-finished history behind, and the conversation is free again.
        assertEquals(2, store.find(existing.id()).orElseThrow().messages().size());
        store.release(store.startOrContinue(existing.id(), "tools"));
    }

    private org.springframework.web.client.RestClient stuckOllamaBuilder() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://ollama.test/api/chat")).andRespond(withSuccess("""
                {"message":{"role":"assistant","content":"",
                 "tool_calls":[{"function":{"name":"calculate","arguments":{"expression":"1"}}}]}}
                """, MediaType.APPLICATION_JSON));
        return builder.build();
    }

    @Test
    void plainChatSendsNoTools() {
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.tools").doesNotExist())
                .andExpect(jsonPath("$.messages[0].content").value("Hi"))
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"Hello!"}}
                        """, MediaType.APPLICATION_JSON));

        assertEquals("Hello!", plainService.ask(ChatRequest.of("Hi", null)).text());
        ollama.verify();
    }

    @Test
    void systemPromptGoesFirstOnEveryCallButIsNotStoredInTheHistory() {
        var store = TestStores.ollama();
        var chat = new OllamaChatService(new OllamaClient(builderFor(ollama2 -> {
            for (String question : List.of("Hi", "Again")) {
                ollama2.expect(requestTo("http://ollama.test/api/chat"))
                        .andExpect(jsonPath("$.messages[0].role").value("system"))
                        .andExpect(jsonPath("$.messages[0].content").value("Talk like a pirate."))
                        .andExpect(jsonPath("$.messages[-1].content").value(question))
                        .andRespond(withSuccess("""
                                {"message":{"role":"assistant","content":"Arr!"}}
                                """, MediaType.APPLICATION_JSON));
            }
        }), "llama3.1:8b"), store);

        var first = chat.ask(new ChatRequest("Hi", null, "Talk like a pirate.", null));
        chat.ask(ChatRequest.of("Again", first.conversationId()));   // no "system": keeps the pirate

        var stored = store.find(first.conversationId()).orElseThrow();
        assertEquals("Talk like a pirate.", stored.systemPrompt());
        assertEquals(4, stored.messages().size());                   // 2 turns; no system message inside
        assertTrue(stored.messages().stream().noneMatch(m -> "system".equals(m.get("role"))));
    }

    @Test
    void samplingOptionsReachOllama() {
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.options.temperature").value(0.0))
                .andExpect(jsonPath("$.options.seed").value(42))
                .andExpect(jsonPath("$.options.top_p").doesNotExist())
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"Hello!"}}
                        """, MediaType.APPLICATION_JSON));

        plainService.ask(new ChatRequest("Hi", null, null, new com.example.ai101.api.ModelOptions(0.0, null, 42, null)));
        ollama.verify();
    }

    @Test
    void noOptionsMeansNoOptionsField() {
        ollama.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(jsonPath("$.options").doesNotExist())
                .andRespond(withSuccess("""
                        {"message":{"role":"assistant","content":"Hello!"}}
                        """, MediaType.APPLICATION_JSON));
        plainService.ask(ChatRequest.of("Hi", null));
        ollama.verify();
    }

    @Test
    void outOfRangeOptionsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new com.example.ai101.api.ModelOptions(3.0, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new com.example.ai101.api.ModelOptions(null, 0.0, null, null));
    }

    private static RestClient builderFor(java.util.function.Consumer<MockRestServiceServer> expectations) {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test");
        expectations.accept(MockRestServiceServer.bindTo(builder).build());
        return builder.build();
    }
}
