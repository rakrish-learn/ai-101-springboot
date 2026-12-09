package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.services.blocking.MessageService;
import com.example.ai101.TestStores;
import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ModelOptions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * What the Claude services would send. The fake client records the request and then fails on purpose, so
 * no response is needed and nothing is ever sent to the real API.
 */
class ClaudeRequestTest {

    private final AnthropicClient client = mock(AnthropicClient.class);
    private final MessageService messages = mock(MessageService.class);
    private final ArgumentCaptor<MessageCreateParams> sent = ArgumentCaptor.forClass(MessageCreateParams.class);

    ClaudeRequestTest() {
        when(client.messages()).thenReturn(messages);
        when(messages.create(sent.capture())).thenThrow(new RuntimeException("stopped by the test"));
    }

    @Test
    void systemPromptIsATopLevelFieldNotAMessage() {
        var chat = new ClaudeChatService(client, TestStores.claude(), "claude-haiku-5-5", 100);

        assertThrows(RuntimeException.class, () -> chat.ask(new ChatRequest("Hi", null, "Talk like a pirate.", null)));

        assertEquals("Talk like a pirate.", sent.getValue().system().orElseThrow().asString());
        assertEquals(1, sent.getValue().messages().size());   // only the user's message
    }

    @Test
    void noSystemPromptMeansNoSystemField() {
        var chat = new ClaudeChatService(client, TestStores.claude(), "claude-haiku-5-5", 100);
        assertThrows(RuntimeException.class, () -> chat.ask(ChatRequest.of("Hi", null)));
        assertTrue(sent.getValue().system().isEmpty());
    }

    @Test
    void samplingOptionsAreRefusedBeforeAnyPaidCall() {
        var chat = new ClaudeChatService(client, TestStores.claude(), "claude-haiku-5-5", 100);
        var tools = new ClaudeToolChatService(client, List.of(), TestStores.claude(), "claude-haiku-5-5", 100, 3);
        var request = new ChatRequest("Hi", null, null, new ModelOptions(0.5, null, null, null));

        var e = assertThrows(IllegalArgumentException.class, () -> chat.ask(request));
        assertTrue(e.getMessage().contains("local models only"));
        assertThrows(IllegalArgumentException.class, () -> tools.ask(request));
        verifyNoInteractions(messages);
    }
}
