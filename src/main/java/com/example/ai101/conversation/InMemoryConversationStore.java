package com.example.ai101.conversation;

import com.example.ai101.trace.AiTrace;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Conversations in a map in the app's memory. Lost on restart. Bounded three ways:
 * messages per conversation, idle time, and number of conversations.
 */
public class InMemoryConversationStore<M> implements ConversationStore<M> {

    private final Map<String, Conversation<M>> conversations = new ConcurrentHashMap<>();
    private final ConversationLimits limits;
    private final String defaultSystemPrompt;
    private final Predicate<M> startsUserTurn;
    private final Clock clock;

    /**
     * @param defaultSystemPrompt for new conversations that don't ask for one; "" for none
     * @param startsUserTurn      true for a message the user typed (not a tool result). History is only ever
     *                            cut right before one of these, so a tool request and its result are never
     *                            separated.
     */
    public InMemoryConversationStore(ConversationLimits limits, String defaultSystemPrompt,
                                     Predicate<M> startsUserTurn, Clock clock) {
        this.limits = limits;
        this.defaultSystemPrompt = defaultSystemPrompt == null ? "" : defaultSystemPrompt;
        this.startsUserTurn = startsUserTurn;
        this.clock = clock;
    }

    @Override
    public synchronized Conversation<M> startOrContinue(String id, String endpoint, String systemPrompt, String model) {
        Instant now = clock.instant();
        removeExpired(now);

        Conversation<M> conversation;
        if (id == null || id.isBlank()) {
            makeRoomForOneMore();
            conversation = new Conversation<>(UUID.randomUUID().toString(), endpoint,
                    systemPrompt != null ? systemPrompt : defaultSystemPrompt, model, now);
            conversations.put(conversation.id(), conversation);
        } else {
            conversation = conversations.get(id);
            if (conversation == null) {
                throw new ConversationNotFoundException(id);
            }
            if (!conversation.endpoint().equals(endpoint)) {
                throw new ConversationEndpointMismatchException(id, conversation.endpoint(), endpoint);
            }
            // Changing who the model is halfway through would make the earlier answers inconsistent.
            if (systemPrompt != null && !systemPrompt.equals(conversation.systemPrompt())) {
                throw new ConversationSystemPromptMismatchException(id);
            }
            // The same for the model: the history was written with it, and answers stay comparable.
            if (model != null && !model.equals(conversation.model())) {
                throw new ConversationModelMismatchException(id, conversation.model(), model);
            }
        }
        // Never wait: a second request on the same conversation at the same time is rejected, otherwise both
        // would read the same old history and one answer would overwrite the other.
        if (!conversation.lock().tryLock()) {
            throw new ConversationBusyException(conversation.id());
        }
        conversation.touch(now);
        return conversation;
    }

    @Override
    public int save(Conversation<M> conversation, List<M> messages) {
        int cut = cutIndex(messages);
        conversation.setMessages(messages.subList(cut, messages.size()));
        conversation.touch(clock.instant());
        if (cut > 0) {
            AiTrace.log.info("conversation {}: dropped {} oldest message(s) to stay within conversation.max-messages",
                    conversation.id(), cut);
        }
        return cut;
    }

    @Override
    public void release(Conversation<M> conversation) {
        if (conversation.lock().isHeldByCurrentThread()) {
            conversation.lock().unlock();
        }
    }

    @Override
    public synchronized Optional<Conversation<M>> find(String id) {
        removeExpired(clock.instant());
        return Optional.ofNullable(conversations.get(id));
    }

    @Override
    public synchronized boolean delete(String id) {
        return conversations.remove(id) != null;
    }

    @Override
    public synchronized int deleteAll() {
        int count = conversations.size();
        conversations.clear();
        return count;
    }

    /**
     * Where to cut so at most max-messages remain: the first user turn inside the last max-messages.
     * If a single turn is longer than the limit (many tool rounds), the whole latest turn is kept.
     */
    private int cutIndex(List<M> messages) {
        int max = limits.maxMessages();
        if (messages.size() <= max) return 0;
        for (int i = messages.size() - max; i < messages.size(); i++) {
            if (startsUserTurn.test(messages.get(i))) return i;
        }
        for (int i = messages.size() - 1; i > 0; i--) {
            if (startsUserTurn.test(messages.get(i))) return i;
        }
        return 0;
    }

    private void removeExpired(Instant now) {
        Instant cutoff = now.minus(limits.idleTimeout());
        conversations.values().removeIf(c -> c.lastUsed().isBefore(cutoff) && !c.lock().isLocked());
    }

    /** At the limit, drop the least recently used conversation that isn't in use right now. */
    private void makeRoomForOneMore() {
        while (conversations.size() >= limits.maxConversations()) {
            Optional<Conversation<M>> oldest = conversations.values().stream()
                    .filter(c -> !c.lock().isLocked())
                    .min(Comparator.comparing(Conversation::lastUsed));
            if (oldest.isEmpty()) return; // all busy: allow going briefly over the limit
            conversations.remove(oldest.get().id());
        }
    }
}
