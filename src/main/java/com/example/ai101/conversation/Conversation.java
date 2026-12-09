package com.example.ai101.conversation;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One stored conversation: its messages in order (user, assistant, tool calls, tool results), which endpoint
 * started it, and when it was last used. {@code M} is the provider's message type.
 */
public final class Conversation<M> {

    private final String id;
    private final String endpoint;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile List<M> messages = List.of();
    private volatile Instant lastUsed;

    Conversation(String id, String endpoint, Instant now) {
        this.id = id;
        this.endpoint = endpoint;
        this.lastUsed = now;
    }

    public String id() {
        return id;
    }

    /** The endpoint that started it, e.g. "chat" or "tools". */
    public String endpoint() {
        return endpoint;
    }

    /** The stored history, read-only. */
    public List<M> messages() {
        return messages;
    }

    public Instant lastUsed() {
        return lastUsed;
    }

    void setMessages(List<M> messages) {
        this.messages = List.copyOf(messages);
    }

    void touch(Instant now) {
        this.lastUsed = now;
    }

    ReentrantLock lock() {
        return lock;
    }
}
