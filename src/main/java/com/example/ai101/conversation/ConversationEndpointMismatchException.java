package com.example.ai101.conversation;

/**
 * A conversation started on one endpoint was sent to another, e.g. a tools conversation to plain chat.
 * Not allowed: Claude rejects tool history when no tools are offered. Returned as 400.
 */
public class ConversationEndpointMismatchException extends IllegalArgumentException {
    public ConversationEndpointMismatchException(String id, String startedOn, String usedOn) {
        super("Conversation " + id + " was started on the '" + startedOn + "' endpoint and can't continue on '"
                + usedOn + "'. Use the same endpoint, or leave out conversationId to start a new one.");
    }
}
