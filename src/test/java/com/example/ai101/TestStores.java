package com.example.ai101;

import com.anthropic.models.messages.MessageParam;
import com.example.ai101.conversation.ConversationLimits;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.conversation.InMemoryConversationStore;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;

/** Fresh conversation stores for tests, with the same default limits as application.properties. */
public final class TestStores {

    public static final ConversationLimits LIMITS = new ConversationLimits(20, Duration.ofMinutes(30), 1000);

    private TestStores() {}

    public static ConversationStore<Map<String, Object>> ollama() {
        return new InMemoryConversationStore<>(LIMITS, m -> "user".equals(m.get("role")), Clock.systemUTC());
    }

    public static ConversationStore<MessageParam> claude() {
        return new InMemoryConversationStore<>(LIMITS, m -> MessageParam.Role.USER.equals(m.role()), Clock.systemUTC());
    }
}
