package com.example.ai101.conversation;

/** Another request is using this conversation right now. Returned as 409. */
public class ConversationBusyException extends RuntimeException {
    public ConversationBusyException(String id) {
        super("Conversation " + id + " is busy with another request. Wait for it to finish, then retry.");
    }
}
