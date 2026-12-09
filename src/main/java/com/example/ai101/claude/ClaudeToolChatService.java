package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ToolAnswer;
import com.example.ai101.conversation.Conversation;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.tools.AgentTool;
import com.example.ai101.tools.ToolCall;
import com.example.ai101.tools.ToolRunner;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Tool-use loop for Claude: send the conversation with the tool list, run every tool Claude asks for, send all
 * results back in one user message, and repeat until Claude stops asking for tools. Billed per call.
 * Same tools as the Ollama version; only the message format differs.
 */
@Service
public class ClaudeToolChatService {

    private final AnthropicClient client;
    private final ToolRunner tools;
    private final ConversationStore<MessageParam> conversations;
    private final String model;
    private final long maxTokens;
    private final int maxToolRounds;

    public ClaudeToolChatService(AnthropicClient client,
                                 List<AgentTool> tools,
                                 ConversationStore<MessageParam> conversations,
                                 @Value("${claude.model}") String model,
                                 @Value("${claude.max-tokens}") long maxTokens,
                                 @Value("${claude.max-tool-rounds:3}") int maxToolRounds) {
        this.client = client;
        this.tools = new ToolRunner(tools);
        this.conversations = conversations;
        this.model = model;
        this.maxTokens = maxTokens;
        this.maxToolRounds = maxToolRounds;
    }

    /** One turn. No conversationId starts a new conversation. */
    public ToolAnswer ask(ChatRequest request) {
        String prompt = request.requireMessage();
        ClaudeChatService.rejectSamplingOptions(request.options());
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        Conversation<MessageParam> conversation =
                conversations.startOrContinue(request.conversationId(), "tools", request.system());
        try {
            // Start from the stored history: this is the whole of Claude's "memory".
            AiTrace.log.info("conversation {} ({} earlier message(s))", conversation.id(), conversation.messages().size());
            MessageCreateParams.Builder params = MessageCreateParams.builder()
                    .model(model)
                    .maxTokens(maxTokens)
                    .messages(conversation.messages())
                    .addUserMessage(prompt);
            // Claude takes the system prompt as a separate top-level field, not as a message.
            if (!conversation.systemPrompt().isBlank()) {
                params.system(conversation.systemPrompt());
            }
            tools.tools().forEach(tool -> params.addTool(tool.claudeDefinition()));
            List<ToolCall> calls = new ArrayList<>();

            for (int round = 0; round <= maxToolRounds; round++) {
                AiTrace.log.info("round {}", round + 1);
                MessageCreateParams apiRequest = params.build();
                ClaudeTrace.request(apiRequest, tools.tools().size());
                long start = System.nanoTime();
                Message response = client.messages().create(apiRequest);
                ClaudeTrace.response(response, System.nanoTime() - start);
                StopReason stop = response.stopReason().orElse(null);

                if (StopReason.REFUSAL.equals(stop)) {
                    throw new IllegalStateException("Claude declined to answer this request.");
                }

                // Not asking for tools: this is the final answer.
                if (!StopReason.TOOL_USE.equals(stop)) {
                    List<MessageParam> history = new ArrayList<>(apiRequest.messages());
                    history.add(response.toParam());
                    conversations.save(conversation, history);
                    return new ToolAnswer(ClaudeReplies.text(response), calls, conversation.id());
                }

                // Keep Claude's turn (with its tool_use blocks), run every tool, and send all results back
                // together in one user message, each linked to its call by tool_use_id. Then ask again.
                params.addMessage(response);
                List<ContentBlockParam> results = new ArrayList<>();
                response.content().forEach(block -> block.toolUse().ifPresent(use -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> input = use._input().convert(Map.class);
                    ToolCall call = tools.run(use.name(), input);
                    calls.add(call);
                    results.add(ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                            .toolUseId(use.id())
                            .content(call.output())
                            .isError(call.error())
                            .build()));
                }));
                params.addUserMessageOfContentBlockParams(results);
            }
            // Nothing is saved when a turn fails, so the stored history never holds a half-finished turn.
            throw new IllegalStateException("Gave up: the model still wanted tools after " + maxToolRounds
                    + " tool rounds (" + (maxToolRounds + 1) + " model calls). Limit: claude.max-tool-rounds.");
        } finally {
            conversations.release(conversation);
        }
    }
}
