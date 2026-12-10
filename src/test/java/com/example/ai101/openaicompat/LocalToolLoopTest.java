package com.example.ai101.openaicompat;

import com.example.ai101.TestStores;
import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ModelOptions;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.openaicompat.OpenAiCompatApi.LocalAnswer;
import com.example.ai101.tools.CalculatorTool;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** The conversation and tool-loop rules of the local chat, against a fake OpenAI-compatible server. */
class LocalToolLoopTest {

    private static final String URL = "http://ollama.test/v1/chat/completions";

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test/v1");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ConversationStore<Map<String, Object>> store = TestStores.ollama();
    private final LocalChatService chat = service(builder.build(), store, 5);

    private static LocalChatService service(RestClient http, ConversationStore<Map<String, Object>> store, int rounds) {
        return new LocalChatService(new OpenAiCompatClient(http), List.of(new CalculatorTool()), store, "llama3.1:8b", rounds);
    }

    private static String answer(String content) {
        return """
                {"choices":[{"message":{"role":"assistant","content":"%s"},"finish_reason":"stop"}],
                 "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}""".formatted(content);
    }

    private static String toolCall(String name, String argumentsJson) {
        return """
                {"choices":[{"message":{"role":"assistant","content":"",
                  "tool_calls":[{"id":"call_1","type":"function","function":{"name":"%s","arguments":%s}}]},
                  "finish_reason":"tool_calls"}]}""".formatted(name, quote(argumentsJson));
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    @Test
    void toolErrorsAndUnknownToolsGoBackToTheModel() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {"choices":[{"message":{"role":"assistant","content":"","tool_calls":[
                  {"id":"a","type":"function","function":{"name":"calculate","arguments":"{\\"expression\\":\\"1 / 0\\"}"}},
                  {"id":"b","type":"function","function":{"name":"launch_rocket","arguments":"{}"}}]}}]}""",
                MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.messages[2].tool_call_id").value("a"))
                .andExpect(jsonPath("$.messages[2].content").value(startsWith("Error: ")))
                .andExpect(jsonPath("$.messages[3].tool_call_id").value("b"))
                .andExpect(jsonPath("$.messages[3].content").value("Error: Unknown tool: launch_rocket"))
                .andRespond(withSuccess(answer("Sorry, I can't do that."), MediaType.APPLICATION_JSON));

        LocalAnswer a = chat.ask(ChatRequest.of("Divide by zero and launch a rocket", null), true);

        assertEquals(2, a.toolCalls().size());
        assertTrue(a.toolCalls().stream().allMatch(c -> c.error()));
        server.verify();
    }

    @Test
    void stopsAModelThatNeverStopsAskingForTools() {
        // The model asks for a tool every time. 2 tool rounds + 1 final try = exactly 3 calls, then stop.
        server.expect(ExpectedCount.times(3), requestTo(URL))
                .andRespond(withSuccess(toolCall("calculate", "{\"expression\":\"1 + 1\"}"), MediaType.APPLICATION_JSON));

        var e = assertThrows(IllegalStateException.class,
                () -> service(builder.build(), store, 2).ask(ChatRequest.of("loop forever", null), true));

        assertTrue(e.getMessage().contains("after 2 tool rounds (3 model calls)"), e.getMessage());
        server.verify(); // exactly 3 calls, no more
    }

    @Test
    void secondTurnSendsTheWholeConversationSoFar() {
        server.expect(requestTo(URL)).andExpect(jsonPath("$.messages.length()").value(1))
                .andRespond(withSuccess(answer("Nice to meet you, Sam."), MediaType.APPLICATION_JSON));
        // Turn 2: the model only "remembers" the name because the app sends turn 1 again.
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.messages.length()").value(3))
                .andExpect(jsonPath("$.messages[0].content").value("My name is Sam."))
                .andExpect(jsonPath("$.messages[1].role").value("assistant"))
                .andExpect(jsonPath("$.messages[1].content").value("Nice to meet you, Sam."))
                .andExpect(jsonPath("$.messages[2].content").value("What is my name?"))
                .andRespond(withSuccess(answer("Your name is Sam."), MediaType.APPLICATION_JSON));

        var first = chat.ask(ChatRequest.of("My name is Sam.", null), false);
        var second = chat.ask(ChatRequest.of("What is my name?", first.conversationId()), false);

        assertEquals(first.conversationId(), second.conversationId());
        assertEquals("Your name is Sam.", second.reply());
        server.verify();
    }

    @Test
    void aFailedTurnIsNotSaved() {
        var existing = store.startOrContinue(null, "tools");
        store.save(existing, new ArrayList<>(List.of(
                Map.<String, Object>of("role", "user", "content", "Hi"),
                Map.<String, Object>of("role", "assistant", "content", "Hello!"))));
        store.release(existing);
        server.expect(requestTo(URL))
                .andRespond(withSuccess(toolCall("calculate", "{\"expression\":\"1\"}"), MediaType.APPLICATION_JSON));

        assertThrows(IllegalStateException.class,
                () -> service(builder.build(), store, 0).ask(ChatRequest.of("loop forever", existing.id()), true));

        // The failed turn left no half-finished history behind, and the conversation is free again.
        assertEquals(2, store.find(existing.id()).orElseThrow().messages().size());
        store.release(store.startOrContinue(existing.id(), "tools"));
    }

    @Test
    void plainChatSendsNoTools() {
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.tools").doesNotExist())
                .andExpect(jsonPath("$.messages[0].content").value("Hi"))
                .andRespond(withSuccess(answer("Hello!"), MediaType.APPLICATION_JSON));

        assertEquals("Hello!", chat.ask(ChatRequest.of("Hi", null), false).reply());
        server.verify();
    }

    @Test
    void systemPromptGoesFirstOnEveryCallButIsNotStoredInTheHistory() {
        for (String question : List.of("Hi", "Again")) {
            server.expect(requestTo(URL))
                    .andExpect(jsonPath("$.messages[0].role").value("system"))
                    .andExpect(jsonPath("$.messages[0].content").value("Talk like a pirate."))
                    .andExpect(jsonPath("$.messages[-1].content").value(question))
                    .andRespond(withSuccess(answer("Arr!"), MediaType.APPLICATION_JSON));
        }

        var first = chat.ask(new ChatRequest("Hi", null, "Talk like a pirate.", null), false);
        chat.ask(ChatRequest.of("Again", first.conversationId()), false);   // no "system": keeps the pirate

        var stored = store.find(first.conversationId()).orElseThrow();
        assertEquals("Talk like a pirate.", stored.systemPrompt());
        assertEquals(4, stored.messages().size());                         // 2 turns; no system message inside
        assertTrue(stored.messages().stream().noneMatch(m -> "system".equals(m.get("role"))));
        server.verify();
    }

    @Test
    void samplingOptionsAreTopLevelFields() {
        // The standard puts them next to "messages"; Ollama's own API nests them in "options".
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.temperature").value(0.0))
                .andExpect(jsonPath("$.seed").value(42))
                .andExpect(jsonPath("$.top_p").doesNotExist())
                .andExpect(jsonPath("$.options").doesNotExist())
                .andRespond(withSuccess(answer("Hello!"), MediaType.APPLICATION_JSON));

        chat.ask(new ChatRequest("Hi", null, null, new ModelOptions(0.0, null, 42, null)), false);
        server.verify();
    }

    @Test
    void noOptionsMeansNoSamplingFields() {
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.temperature").doesNotExist())
                .andExpect(jsonPath("$.seed").doesNotExist())
                .andExpect(jsonPath("$.reasoning_effort").doesNotExist())
                .andRespond(withSuccess(answer("Hello!"), MediaType.APPLICATION_JSON));
        chat.ask(ChatRequest.of("Hi", null), false);
        server.verify();
    }

    @Test
    void outOfRangeOptionsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ModelOptions(3.0, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new ModelOptions(null, 0.0, null, null));
    }
}
