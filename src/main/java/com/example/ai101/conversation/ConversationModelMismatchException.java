package com.example.ai101.conversation;

/**
 * A request continuing a conversation asked for a different model. Not allowed: a conversation keeps the
 * model it started with. Returned as 400.
 */
public class ConversationModelMismatchException extends IllegalArgumentException {
    public ConversationModelMismatchException(String id, String model, String requested) {
        super("Conversation " + id + " uses " + model + ", and the model can't change. Leave out 'model' to keep "
                + "it, or leave out conversationId to start a new conversation with " + requested + ".");
    }
}
