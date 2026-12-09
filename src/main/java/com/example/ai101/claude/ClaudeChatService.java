package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.StopReason;
import com.example.ai101.api.ChatAnswer;
import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ModelOptions;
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

    /** One turn. No conversationId starts a new conversation. */
    public ChatAnswer ask(ChatRequest request) {
        String prompt = request.requireMessage();
        rejectSamplingOptions(request.options());
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        Conversation<MessageParam> conversation =
                conversations.startOrContinue(request.conversationId(), "chat", request.system());
        try {
            // Start from the stored history: this is the whole of Claude's "memory" of the conversation.
            AiTrace.log.info("conversation {} ({} earlier message(s))", conversation.id(), conversation.messages().size());
            MessageCreateParams.Builder builder = MessageCreateParams.builder()
                    .model(model)
                    .maxTokens(maxTokens)
                    .messages(conversation.messages())
                    .addUserMessage(prompt);
            // Claude takes the system prompt as a separate top-level field, not as a message.
            if (!conversation.systemPrompt().isBlank()) {
                builder.system(conversation.systemPrompt());
            }
            MessageCreateParams params = builder.build();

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

    /**
     * Current Claude models reject temperature, top_p and top_k (the API returns 400), so sampling settings
     * are refused here, before any paid call. Claude's replacement is "effort", which controls how much the
     * model thinks, not how random it is.
     */
    static void rejectSamplingOptions(ModelOptions options) {
        if (options != null) {
            throw new IllegalArgumentException("'options' (temperature, top_p, seed, num_ctx) work on the local models "
                    + "only: current Claude models no longer accept sampling settings. Leave out 'options' for "
                    + "Claude, or try them on /api/chat.");
        }
    }
}
