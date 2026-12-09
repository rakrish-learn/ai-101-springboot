package com.example.ai101.conversation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** The conversation.* settings from application.properties, shared by the Ollama and Claude stores. */
@Component
public class ConversationLimits {

    private final int maxMessages;
    private final Duration idleTimeout;
    private final int maxConversations;

    public ConversationLimits(@Value("${conversation.max-messages:20}") int maxMessages,
                              @Value("${conversation.idle-timeout:30m}") Duration idleTimeout,
                              @Value("${conversation.max-conversations:1000}") int maxConversations) {
        if (maxMessages < 2 || maxConversations < 1 || idleTimeout.isNegative() || idleTimeout.isZero()) {
            throw new IllegalArgumentException("conversation.* limits must be positive (max-messages at least 2)");
        }
        this.maxMessages = maxMessages;
        this.idleTimeout = idleTimeout;
        this.maxConversations = maxConversations;
    }

    public int maxMessages() {
        return maxMessages;
    }

    public Duration idleTimeout() {
        return idleTimeout;
    }

    public int maxConversations() {
        return maxConversations;
    }
}
