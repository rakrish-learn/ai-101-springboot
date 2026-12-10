package com.example.ai101.conversation;

import java.util.List;
import java.util.Optional;

/**
 * Keeps conversations between requests. The model remembers nothing: "memory" means the app stores the
 * history here and sends all of it with every call.
 * <p>
 * Usage, one turn:
 * <pre>
 * Conversation&lt;M&gt; c = store.startOrContinue(id, "chat");   // reserved for this request
 * try {
 *     List&lt;M&gt; messages = new ArrayList&lt;&gt;(c.messages());
 *     ... add the user message, call the model, add its reply ...
 *     store.save(c, messages);                             // only after success
 * } finally {
 *     store.release(c);
 * }
 * </pre>
 * Code depends on this interface, not on where conversations live, so an in-memory store can later be
 * replaced by Redis or a database without changing the chat services.
 */
public interface ConversationStore<M> {

    /**
     * With {@code id == null}: starts a new conversation with {@code systemPrompt}, or the default one if
     * that is null. Otherwise continues that conversation, which keeps its own system prompt.
     * The conversation is reserved for the caller until {@link #release}.
     *
     * @throws ConversationNotFoundException     the id is unknown or expired (404)
     * @throws ConversationEndpointMismatchException the id belongs to another endpoint (400)
     * @throws ConversationSystemPromptMismatchException a different system prompt for an existing one (400)
     * @throws ConversationBusyException         another request is using it right now (409)
     */
    default Conversation<M> startOrContinue(String id, String endpoint, String systemPrompt) {
        return startOrContinue(id, endpoint, systemPrompt, null);
    }

    /**
     * The same, for stores where a request chooses the model. A new conversation keeps {@code model}; a
     * continued one keeps its own, and {@code model} may be null (use it) or the same.
     *
     * @throws ConversationModelMismatchException a different model for an existing conversation (400)
     */
    Conversation<M> startOrContinue(String id, String endpoint, String systemPrompt, String model);

    /** {@link #startOrContinue(String, String, String)} with the default system prompt. */
    default Conversation<M> startOrContinue(String id, String endpoint) {
        return startOrContinue(id, endpoint, null);
    }

    /** Stores the new history, trimmed to the size limit. Returns how many old messages were dropped. */
    int save(Conversation<M> conversation, List<M> messages);

    /** Ends the reservation made by {@link #startOrContinue}. Always call it, in a finally block. */
    void release(Conversation<M> conversation);

    /** For inspecting a conversation. Empty if unknown or expired. */
    Optional<Conversation<M>> find(String id);

    /** Returns false if there was no such conversation. */
    boolean delete(String id);

    /**
     * Forgets every conversation. Returns how many were removed. A request still running on one finishes
     * normally, but its turn isn't kept.
     */
    int deleteAll();
}
