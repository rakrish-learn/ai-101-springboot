package com.example.ai101.conversation;

/**
 * A request continuing a conversation asked for a different system prompt. Not allowed: a conversation keeps
 * the system prompt it started with, so earlier answers and new ones come from the same instructions.
 * Returned as 400.
 */
public class ConversationSystemPromptMismatchException extends IllegalArgumentException {
    public ConversationSystemPromptMismatchException(String id) {
        super("Conversation " + id + " already has a system prompt, and it can't change. Leave out 'system' to "
                + "keep it, or leave out conversationId to start a new conversation with the new one. "
                + "GET the conversation to see its system prompt.");
    }
}
