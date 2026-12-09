package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.StopReason;
import com.example.ai101.api.ChatAnswer;
import com.example.ai101.conversation.Conversation;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** Plain chat with Claude: the stored history plus the new question, one API call, no tools. Billed. */
@Service
public class ClaudeChatService {

    private final AnthropicClient client;
    private final ConversationStore<MessageParam> conversations;
    private final String model;
    private final long maxTokens;

    public ClaudeChatService(AnthropicClient client,
                             ConversationStore<MessageParam> conversations,
                             @Value("${claude.model}") String model,
                             @Value("${claude.max-tokens}") long maxTokens) {
        this.client = client;
        this.conversations = conversations;
        this.model = model;
        this.maxTokens = maxTokens;
    }

    /** One turn. {@code conversationId} null starts a new conversation. */
    public ChatAnswer ask(String prompt, String conversationId) {
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        Conversation<MessageParam> conversation = conversations.startOrContinue(conversationId, "chat");
        try {
            // Start from the stored history: this is the whole of Claude's "memory" of the conversation.
            AiTrace.log.info("conversation {} ({} earlier message(s))", conversation.id(), conversation.messages().size());
            MessageCreateParams params = MessageCreateParams.builder()
                    .model(model)
                    .maxTokens(maxTokens)
                    .messages(conversation.messages())
                    .addUserMessage(prompt)
                    .build();

            ClaudeTrace.request(params, 0);
            long start = System.nanoTime();
            Message response = client.messages().create(params);
            ClaudeTrace.response(response, System.nanoTime() - start);

            if (response.stopReason().map(StopReason.REFUSAL::equals).orElse(false)) {
                throw new IllegalStateException("Claude declined to answer this request.");
            }

            List<MessageParam> history = new ArrayList<>(params.messages());
            history.add(response.toParam());
            conversations.save(conversation, history);
            return new ChatAnswer(ClaudeReplies.text(response), conversation.id());
        } finally {
            conversations.release(conversation);
        }
    }
}
