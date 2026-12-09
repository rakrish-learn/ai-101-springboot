package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.MessageParam;
import com.example.ai101.conversation.ConversationLimits;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.conversation.InMemoryConversationStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClaudeConfig {

    /** One shared, thread-safe client. Reads ANTHROPIC_API_KEY (or other SDK credentials) from the environment. */
    @Bean(destroyMethod = "close")
    public AnthropicClient anthropicClient() {
        return AnthropicOkHttpClient.fromEnv();
    }

    /** Conversations for Claude, in the SDK's message format. */
    @Bean
    public ConversationStore<MessageParam> claudeConversations(ConversationLimits limits,
                                                               @Value("${chat.system-prompt:}") String systemPrompt) {
        return new InMemoryConversationStore<>(limits, systemPrompt, ClaudeConfig::startsUserTurn, Clock.systemUTC());
    }

    /**
     * True for a message the user typed. Claude sends tool results back as role "user" messages too, so those
     * are excluded: history is never cut between Claude's tool_use and its tool_result, which Claude rejects.
     */
    static boolean startsUserTurn(MessageParam message) {
        if (!MessageParam.Role.USER.equals(message.role())) return false;
        return message.content().contentBlockParams()
                .map(blocks -> blocks.stream().noneMatch(block -> block.isToolResult()))
                .orElse(true);
    }
}
