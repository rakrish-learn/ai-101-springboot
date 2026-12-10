package com.example.ai101.openaicompat;

import com.example.ai101.TestStores;
import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ModelOptions;
import com.example.ai101.conversation.ConversationModelMismatchException;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.openaicompat.OpenAiCompatApi.LocalAnswer;
import com.example.ai101.tools.CalculatorTool;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Local chat through the OpenAI-compatible API, against a fake server: no model, no network. */
class LocalChatTest {

    private static final String URL = "http://ollama.test/v1/chat/completions";

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test/v1");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ConversationStore<Map<String, Object>> store = TestStores.ollama();
    private final LocalChatService chat = new LocalChatService(new OpenAiCompatClient(builder.build()),
            List.of(new CalculatorTool()), store, "llama3.1:8b", 5);

    private static String answer(String content, String reasoning) {
        return """
                {"model":"m","choices":[{"message":{"role":"assistant","content":"%s"%s},"finish_reason":"stop"}],
                 "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}"""
                .formatted(content, reasoning == null ? "" : ",\"reasoning\":\"" + reasoning + "\"");
    }

    private void expectAnswer(String model, String content) {
        server.expect(requestTo(URL)).andExpect(jsonPath("$.model").value(model))
                .andRespond(withSuccess(answer(content, null), MediaType.APPLICATION_JSON));
    }

    @Test
    void runsTheToolLoopInTheOpenAiFormat() {
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.model").value("qwen3.5:9b"))
                .andExpect(jsonPath("$.tools[0].type").value("function"))
                .andExpect(jsonPath("$.tools[0].function.name").value("calculate"))
                .andExpect(jsonPath("$.reasoning_effort").value("high"))
                .andExpect(jsonPath("$.temperature").value(0.0))
                .andRespond(withSuccess("""
                        {"choices":[{"message":{"role":"assistant","content":"","reasoning":"Use the calculator.",
                          "tool_calls":[{"id":"call_1","type":"function",
                            "function":{"name":"calculate","arguments":"{\\"expression\\":\\"17 * 23\\"}"}}]},
                          "finish_reason":"tool_calls"}],
                         "usage":{"prompt_tokens":100,"completion_tokens":20,"total_tokens":120}}""", MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL))
                // the model's turn goes back without its reasoning; the result carries the call's id
                .andExpect(jsonPath("$.messages[1].role").value("assistant"))
                .andExpect(jsonPath("$.messages[1].reasoning").doesNotExist())
                .andExpect(jsonPath("$.messages[1].tool_calls[0].function.arguments").value("{\"expression\":\"17 * 23\"}"))
                .andExpect(jsonPath("$.messages[2].role").value("tool"))
                .andExpect(jsonPath("$.messages[2].tool_call_id").value("call_1"))
                .andExpect(jsonPath("$.messages[2].content").value("391"))
                .andRespond(withSuccess(answer("17 × 23 = 391.", "The tool said 391."), MediaType.APPLICATION_JSON));

        LocalAnswer a = chat.ask(new ChatRequest("What is 17 * 23?", null, null, ModelOptions.temperature(0),
                "qwen3.5:9b", "high"), true);

        assertEquals("qwen3.5:9b", a.model());
        assertEquals("17 × 23 = 391.", a.reply());
        assertEquals("Use the calculator.\n\n---\n\nThe tool said 391.", a.thinking());
        assertEquals("391", a.toolCalls().getFirst().output());
        assertEquals(110, a.usage().promptTokens());            // both calls added up
        assertEquals(25, a.usage().completionTokens());
        server.verify();
        assertTrue(store.find(a.conversationId()).orElseThrow().messages().stream()
                .noneMatch(m -> m.containsKey("reasoning")));   // not kept
    }

    @Test
    void aConversationKeepsItsModel() {
        expectAnswer("qwen3.5:9b", "Hi Sam.");
        expectAnswer("qwen3.5:9b", "You are Sam.");      // no model given: the conversation's own
        LocalAnswer first = chat.ask(new ChatRequest("I'm Sam", null, null, null, "qwen3.5:9b", null), false);
        LocalAnswer second = chat.ask(new ChatRequest("Who am I?", first.conversationId(), null, null, null, null), false);
        assertEquals("qwen3.5:9b", second.model());
        server.verify();

        assertThrows(ConversationModelMismatchException.class, () -> chat.ask(
                new ChatRequest("Hi", first.conversationId(), null, null, "gemma4:e4b", null), false));
        assertEquals("qwen3.5:9b", store.find(first.conversationId()).orElseThrow().model());
    }

    @Test
    void noModelMeansTheDefault() {
        expectAnswer("llama3.1:8b", "Hello.");
        assertEquals("llama3.1:8b", chat.ask(ChatRequest.of("Hi", null), false).model());
        server.verify();
    }

    @Test
    void argumentsThatAreNotJsonGoBackAsAnError() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {"choices":[{"message":{"role":"assistant","content":"",
                  "tool_calls":[{"id":"call_9","type":"function","function":{"name":"calculate","arguments":"17 * 23"}}]}}]}""",
                MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.messages[2].content").value(startsWith("Error: Invalid arguments")))
                .andRespond(withSuccess(answer("Sorry.", null), MediaType.APPLICATION_JSON));

        LocalAnswer a = chat.ask(ChatRequest.of("17 * 23?", null), true);
        assertTrue(a.toolCalls().getFirst().error());
        server.verify();
    }

    @Test
    void aMissingModelIsA400WithTheFix() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"model \\\"nope\\\" not found\"}}"));
        var e = assertThrows(IllegalArgumentException.class,
                () -> chat.ask(new ChatRequest("Hi", null, null, null, "nope", null), false));
        assertTrue(e.getMessage().contains("ollama pull nope"), e.getMessage());
        assertTrue(store.find("x").isEmpty());
    }

    @Test
    void rejectsWhatThisApiCannotDoBeforeAnyCall() {
        assertThrows(IllegalArgumentException.class, () -> chat.ask(
                new ChatRequest("Hi", null, null, new ModelOptions(null, null, null, 4096), null, null), false));
        assertThrows(IllegalArgumentException.class, () -> chat.ask(
                new ChatRequest("Hi", null, null, null, null, "extreme"), false));
        server.verify();   // nothing was called
    }

    @Test
    void sendsTheApiKeyOnlyWhenOneIsSet() {
        RestClient.Builder withKey = OpenAiCompatConfig.withApiKey(RestClient.builder().baseUrl("http://x.test/v1"), "secret");
        MockRestServiceServer keyed = MockRestServiceServer.bindTo(withKey).build();
        keyed.expect(requestTo("http://x.test/v1/chat/completions"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer secret"))
                .andRespond(withSuccess(answer("ok", null), MediaType.APPLICATION_JSON));
        new OpenAiCompatClient(withKey.build()).chat("m", null, List.of(), List.of(), null, null);
        keyed.verify();

        RestClient.Builder noKey = OpenAiCompatConfig.withApiKey(RestClient.builder().baseUrl("http://x.test/v1"), "");
        MockRestServiceServer plain = MockRestServiceServer.bindTo(noKey).build();
        plain.expect(requestTo("http://x.test/v1/chat/completions"))
                .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withSuccess(answer("ok", null), MediaType.APPLICATION_JSON));
        new OpenAiCompatClient(noKey.build()).chat("m", null, List.of(), List.of(), null, null);
        plain.verify();
    }
}
