package com.example.ai101;

import com.example.ai101.api.ApiExceptionHandler;
import com.example.ai101.claude.ClaudeChatService;
import com.example.ai101.claude.ClaudeController;
import com.example.ai101.claude.ClaudeExceptionHandler;
import com.example.ai101.claude.ClaudeToolChatService;
import com.example.ai101.llama.LlamaChatService;
import com.example.ai101.llama.LlamaController;
import com.example.ai101.llama.OllamaExceptionHandler;
import com.example.ai101.llama.LlamaToolChatService;
import com.example.ai101.tools.ToolAnswer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The URL decides the model: Llama by default, Claude only on /api/claude/... . All services are mocks. */
class RoutingTest {

    private final LlamaChatService llama = mock(LlamaChatService.class);
    private final LlamaToolChatService llamaTools = mock(LlamaToolChatService.class);
    private final ClaudeChatService claude = mock(ClaudeChatService.class);
    private final ClaudeToolChatService claudeTools = mock(ClaudeToolChatService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        when(llama.model()).thenReturn("llama3.1:8b");
        when(llama.ask(anyString())).thenReturn("from llama");
        when(llamaTools.model()).thenReturn("llama3.1:8b");
        when(llamaTools.ask(anyString())).thenReturn(new ToolAnswer("llama tools", List.of()));
        when(claude.ask(anyString())).thenReturn("from claude");
        when(claudeTools.ask(anyString())).thenReturn(new ToolAnswer("claude tools", List.of()));

        mvc = MockMvcBuilders.standaloneSetup(
                        new LlamaController(llama, llamaTools),
                        new ClaudeController(claude, claudeTools, "claude-haiku-5-5"))
                .setControllerAdvice(new ApiExceptionHandler(), new ClaudeExceptionHandler(),
                        new OllamaExceptionHandler("llama3.1:8b"))
                .build();
    }

    private org.springframework.test.web.servlet.ResultActions send(String path) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"));
    }

    @Test
    void pathsWithoutModelUseLlamaAndNeverClaude() throws Exception {
        send("/api/chat").andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("llama3.1:8b"))
                .andExpect(jsonPath("$.reply").value("from llama"));
        send("/api/tools/chat").andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("llama tools"));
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

        verify(claude).ask("hi");
        verify(claudeTools).ask("hi");
        verify(llama, never()).ask(anyString());
        verify(llamaTools, never()).ask(anyString());
    }

    @Test
    void ollamaDownGives503AndDoesNotFallBackToClaude() throws Exception {
        when(llama.ask(anyString())).thenThrow(new ResourceAccessException("Connection refused"));

        send("/api/chat").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("ollama serve")));

        verifyNoInteractions(claude, claudeTools);
    }

    @Test
    void emptyMessageIs400() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"\"}"))
                .andExpect(status().isBadRequest());
    }
}
