package com.example.ai101.conversation;

/** Unknown or expired conversation id. Returned as 404. */
public class ConversationNotFoundException extends RuntimeException {
    public ConversationNotFoundException(String id) {
        super("Conversation not found or expired: " + id + ". Leave out conversationId to start a new one.");
    }
}
