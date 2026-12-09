package com.example.ai101;

import com.example.ai101.api.ChatApi.ChatRequest;
import com.anthropic.models.messages.MessageParam;
import com.example.ai101.api.ApiExceptionHandler;
import com.example.ai101.api.ChatAnswer;
import com.example.ai101.claude.ClaudeChatService;
import com.example.ai101.claude.ClaudeController;
import com.example.ai101.claude.ClaudeExceptionHandler;
import com.example.ai101.claude.ClaudeToolChatService;
import com.example.ai101.conversation.ConversationBusyException;
import com.example.ai101.conversation.ConversationEndpointMismatchException;
import com.example.ai101.conversation.ConversationNotFoundException;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.ollama.OllamaChatService;
import com.example.ai101.ollama.OllamaController;
import com.example.ai101.ollama.OllamaToolChatService;
import com.example.ai101.ollama.OllamaExceptionHandler;
import com.example.ai101.api.ToolAnswer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.ResourceAccessException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The URL decides the model: Llama by default, Claude only on /api/claude/... . All chat services are mocks. */
class RoutingTest {

    private final OllamaChatService llama = mock(OllamaChatService.class);
    private final OllamaToolChatService llamaTools = mock(OllamaToolChatService.class);
    private final ClaudeChatService claude = mock(ClaudeChatService.class);
    private final ClaudeToolChatService claudeTools = mock(ClaudeToolChatService.class);
    private final ConversationStore<Map<String, Object>> llamaStore = TestStores.ollama();
    private final ConversationStore<MessageParam> claudeStore = TestStores.claude();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        when(llama.model()).thenReturn("llama3.1:8b");
        when(llama.ask(any())).thenReturn(new ChatAnswer("from llama", "conv-1"));
        when(llamaTools.model()).thenReturn("llama3.1:8b");
        when(llamaTools.ask(any())).thenReturn(new ToolAnswer("llama tools", List.of(), "conv-2"));
        when(claude.ask(any())).thenReturn(new ChatAnswer("from claude", "conv-3"));
        when(claudeTools.ask(any())).thenReturn(new ToolAnswer("claude tools", List.of(), "conv-4"));

        mvc = MockMvcBuilders.standaloneSetup(
                        new OllamaController(llama, llamaTools, llamaStore),
                        new ClaudeController(claude, claudeTools, claudeStore, "claude-haiku-5-5"))
                .setControllerAdvice(new ApiExceptionHandler(), new ClaudeExceptionHandler(),
                        new OllamaExceptionHandler("llama3.1:8b"))
                .build();
    }

    private ResultActions send(String path) throws Exception {
        return send(path, "{\"message\":\"hi\"}");
    }

    private ResultActions send(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void pathsWithoutModelUseLlamaAndNeverClaude() throws Exception {
        send("/api/chat").andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("llama3.1:8b"))
                .andExpect(jsonPath("$.reply").value("from llama"))
                .andExpect(jsonPath("$.conversationId").value("conv-1"));
        send("/api/tools/chat").andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("llama tools"))
                .andExpect(jsonPath("$.conversationId").value("conv-2"));
        send("/api/llama/chat").andExpect(jsonPath("$.reply").value("from llama"));
        send("/api/llama/tools/chat").andExpect(jsonPath("$.reply").value("llama tools"));

        verifyNoInteractions(claude, claudeTools);
    }

    @Test
    void claudeOnlyWhenPathNamesIt() throws Exception {
        send("/api/claude/chat").andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("claude-haiku-5-5"))
                .andExpect(jsonPath("$.reply").value("from claude"));
        send("/api/claude/tools/chat").andExpect(jsonPath("$.reply").value("claude tools"));

        verify(claude).ask(ChatRequest.of("hi", null));
        verify(claudeTools).ask(ChatRequest.of("hi", null));
        verify(llama, never()).ask(any());
        verify(llamaTools, never()).ask(any());
    }

    @Test
    void conversationIdIsPassedThrough() throws Exception {
        send("/api/chat", "{\"message\":\"hi\",\"conversationId\":\"abc\"}").andExpect(status().isOk());
        verify(llama).ask(ChatRequest.of("hi", "abc"));
    }

    @Test
    void conversationErrorsMapToStatusCodes() throws Exception {
        when(llama.ask(argThat(r -> r != null && r.conversationId() == null))).thenReturn(new ChatAnswer("ok", "x"));
        when(llama.ask(ChatRequest.of("hi", "gone"))).thenThrow(new ConversationNotFoundException("gone"));
        when(llama.ask(ChatRequest.of("hi", "tools-one"))).thenThrow(new ConversationEndpointMismatchException("tools-one", "tools", "chat"));
        when(llama.ask(ChatRequest.of("hi", "busy"))).thenThrow(new ConversationBusyException("busy"));

        send("/api/chat", "{\"message\":\"hi\",\"conversationId\":\"gone\"}").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(containsString("not found or expired")));
        send("/api/chat", "{\"message\":\"hi\",\"conversationId\":\"tools-one\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("started on the 'tools' endpoint")));
        send("/api/chat", "{\"message\":\"hi\",\"conversationId\":\"busy\"}").andExpect(status().isConflict());
    }

    @Test
    void conversationsCanBeViewedAndDeleted() throws Exception {
        var conversation = llamaStore.startOrContinue(null, "chat");
        llamaStore.save(conversation, new ArrayList<>(List.of(
                Map.of("role", "user", "content", "My name is Sam."),
                Map.of("role", "assistant", "content", "Nice to meet you, Sam."))));
        llamaStore.release(conversation);
        String path = "/api/llama/conversations/" + conversation.id();

        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$.endpoint").value("chat"))
                .andExpect(jsonPath("$.messageCount").value(2))
                .andExpect(jsonPath("$.messages[0].content").value("My name is Sam."));
        mvc.perform(delete(path)).andExpect(status().isNoContent());
        mvc.perform(get(path)).andExpect(status().isNotFound());
        mvc.perform(delete(path)).andExpect(status().isNotFound());
        mvc.perform(get("/api/claude/conversations/unknown")).andExpect(status().isNotFound());
        verifyNoInteractions(claude, claudeTools);
    }

    @Test
    void deleteAllClearsOnlyThatProvidersConversations() throws Exception {
        for (int i = 0; i < 2; i++) llamaStore.release(llamaStore.startOrContinue(null, "chat"));
        var claudeConversation = claudeStore.startOrContinue(null, "chat");
        claudeStore.release(claudeConversation);

        mvc.perform(delete("/api/llama/conversations")).andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(2));
        mvc.perform(delete("/api/llama/conversations")).andExpect(jsonPath("$.deleted").value(0));
        // Claude's store is untouched by the Llama delete-all.
        mvc.perform(get("/api/claude/conversations/" + claudeConversation.id())).andExpect(status().isOk());
        mvc.perform(delete("/api/claude/conversations")).andExpect(jsonPath("$.deleted").value(1));
        verifyNoInteractions(claude, claudeTools);
    }

    @Test
    void ollamaDownGives503AndDoesNotFallBackToClaude() throws Exception {
        when(llama.ask(any())).thenThrow(new ResourceAccessException("Connection refused"));

        send("/api/chat").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value(containsString("ollama serve")));

        verifyNoInteractions(claude, claudeTools);
    }

    @Test
    void emptyMessageIs400() throws Exception {
        send("/api/chat", "{\"message\":\"\"}").andExpect(status().isBadRequest());
    }
}
