package com.example.ai101.conversation;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One stored conversation: its system prompt, its messages in order (user, assistant, tool calls, tool
 * results), which endpoint started it, and when it was last used. {@code M} is the provider's message type.
 * <p>
 * The system prompt is kept apart from the messages: it is fixed for the whole conversation, sent with every
 * call, and never dropped by the history limit.
 */
public final class Conversation<M> {

    private final String id;
    private final String endpoint;
    private final String systemPrompt;
    private final String model;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile List<M> messages = List.of();
    private volatile Instant lastUsed;

    Conversation(String id, String endpoint, String systemPrompt, String model, Instant now) {
        this.id = id;
        this.endpoint = endpoint;
        this.systemPrompt = systemPrompt;
        this.model = model;
        this.lastUsed = now;
    }

    public String id() {
        return id;
    }

    /** The endpoint that started it, e.g. "chat" or "tools". */
    public String endpoint() {
        return endpoint;
    }

    /** Fixed when the conversation started. Empty means none. */
    public String systemPrompt() {
        return systemPrompt;
    }

    /** The model it started with, for stores where a request can choose one (local models); else null. */
    public String model() {
        return model;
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
