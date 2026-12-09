package com.example.ai101.conversation;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Store rules, with plain strings as messages: "u…" = user turn, "a…" = assistant, "t…" = tool result. */
class InMemoryConversationStoreTest {

    /** A clock the test can move forward. */
    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-08T12:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final TestClock clock = new TestClock();

    private InMemoryConversationStore<String> store(int maxMessages, int maxConversations) {
        return new InMemoryConversationStore<>(
                new ConversationLimits(maxMessages, Duration.ofMinutes(30), maxConversations),
                "Default prompt.", m -> m.startsWith("u"), clock);
    }

    /** Runs one successful turn: reserve, save, release. */
    private String turn(InMemoryConversationStore<String> store, String id, String endpoint, String... messages) {
        Conversation<String> c = store.startOrContinue(id, endpoint);
        try {
            List<String> all = new ArrayList<>(c.messages());
            all.addAll(List.of(messages));
            store.save(c, all);
            return c.id();
        } finally {
            store.release(c);
        }
    }

    @Test
    void newConversationGetsAnIdAndKeepsHistory() {
        var store = store(20, 10);
        String id = turn(store, null, "chat", "u1", "a1");
        turn(store, id, "chat", "u2", "a2");
        assertEquals(List.of("u1", "a1", "u2", "a2"), store.find(id).orElseThrow().messages());
    }

    @Test
    void unknownIdAndWrongEndpointAreRejected() {
        var store = store(20, 10);
        assertThrows(ConversationNotFoundException.class, () -> store.startOrContinue("nope", "chat"));
        String id = turn(store, null, "tools", "u1", "a1");
        var e = assertThrows(ConversationEndpointMismatchException.class, () -> store.startOrContinue(id, "chat"));
        assertTrue(e.getMessage().contains("'tools'"));
    }

    @Test
    void trimsOnlyBeforeAUserTurnSoToolPairsStayTogether() {
        var store = store(4, 10);
        String id = turn(store, null, "tools", "u1", "a1-call", "t1-result", "a1");
        // 8 messages, limit 4: the last 4 start with "t2-result", so cut at the next user turn instead.
        turn(store, id, "tools", "u2", "a2-call", "t2-result", "a2", "u3", "a3");
        assertEquals(List.of("u3", "a3"), store.find(id).orElseThrow().messages());
    }

    @Test
    void aSingleTurnLongerThanTheLimitIsKeptWhole() {
        var store = store(2, 10);
        String id = turn(store, null, "tools", "u1", "a1-call", "t1", "a1-call", "t2", "a1");
        assertEquals(6, store.find(id).orElseThrow().messages().size());
    }

    @Test
    void idleConversationsExpire() {
        var store = store(20, 10);
        String id = turn(store, null, "chat", "u1", "a1");
        clock.now = clock.now.plus(Duration.ofMinutes(29));
        assertTrue(store.find(id).isPresent());
        clock.now = clock.now.plus(Duration.ofMinutes(31)); // 31 min since last use
        assertTrue(store.find(id).isEmpty());
        assertThrows(ConversationNotFoundException.class, () -> store.startOrContinue(id, "chat"));
    }

    @Test
    void atTheLimitTheLeastRecentlyUsedIsDropped() {
        var store = store(20, 2);
        String first = turn(store, null, "chat", "u1");
        clock.now = clock.now.plusSeconds(1);
        String second = turn(store, null, "chat", "u1");
        clock.now = clock.now.plusSeconds(1);
        turn(store, first, "chat", "u2");        // first is now the most recently used
        clock.now = clock.now.plusSeconds(1);
        turn(store, null, "chat", "u1");         // third conversation: second must go
        assertTrue(store.find(first).isPresent());
        assertTrue(store.find(second).isEmpty());
    }

    @Test
    void aConversationInUseRejectsASecondRequest() throws Exception {
        var store = store(20, 10);
        String id = turn(store, null, "chat", "u1", "a1");
        Conversation<String> inUse = store.startOrContinue(id, "chat");
        try {
            // A different thread (like a second HTTP request) must be turned away, not wait.
            Throwable[] seen = new Throwable[1];
            Thread other = new Thread(() -> {
                try { store.startOrContinue(id, "chat"); } catch (Throwable t) { seen[0] = t; }
            });
            other.start();
            other.join();
            assertInstanceOf(ConversationBusyException.class, seen[0]);
        } finally {
            store.release(inUse);
        }
        turn(store, id, "chat", "u2"); // free again afterwards
    }

    @Test
    void deleteAllRemovesEveryConversation() {
        var store = store(20, 10);
        String a = turn(store, null, "chat", "u1");
        String b = turn(store, null, "tools", "u1");
        assertEquals(2, store.deleteAll());
        assertTrue(store.find(a).isEmpty());
        assertTrue(store.find(b).isEmpty());
        assertEquals(0, store.deleteAll());
    }

    @Test
    void aTurnStillRunningDuringDeleteAllIsNotKept() {
        var store = store(20, 10);
        Conversation<String> running = store.startOrContinue(null, "chat");
        store.deleteAll();
        store.save(running, List.of("u1", "a1"));   // the running request finishes afterwards
        store.release(running);
        assertTrue(store.find(running.id()).isEmpty());
    }

    @Test
    void deleteRemovesIt() {
        var store = store(20, 10);
        String id = turn(store, null, "chat", "u1");
        assertTrue(store.delete(id));
        assertFalse(store.delete(id));
        assertTrue(store.find(id).isEmpty());
    }

    @Test
    void aConversationKeepsTheSystemPromptItStartedWith() {
        var store = store(20, 10);
        Conversation<String> withDefault = store.startOrContinue(null, "chat");
        store.release(withDefault);
        assertEquals("Default prompt.", withDefault.systemPrompt());

        Conversation<String> pirate = store.startOrContinue(null, "chat", "Talk like a pirate.");
        store.release(pirate);
        assertEquals("Talk like a pirate.", pirate.systemPrompt());

        Conversation<String> none = store.startOrContinue(null, "chat", "");
        store.release(none);
        assertEquals("", none.systemPrompt());

        // Continuing: leaving it out or repeating it is fine; changing it is not.
        store.release(store.startOrContinue(pirate.id(), "chat"));
        store.release(store.startOrContinue(pirate.id(), "chat", "Talk like a pirate."));
        assertThrows(ConversationSystemPromptMismatchException.class,
                () -> store.startOrContinue(pirate.id(), "chat", "Talk like a robot."));
        // The failed attempt didn't leave the conversation reserved.
        store.release(store.startOrContinue(pirate.id(), "chat"));
    }
}
