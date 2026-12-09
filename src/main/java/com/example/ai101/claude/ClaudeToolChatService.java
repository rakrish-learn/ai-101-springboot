package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;
import com.example.ai101.conversation.Conversation;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.tools.AgentTool;
import com.example.ai101.tools.ToolAnswer;
import com.example.ai101.tools.ToolCall;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ClaudeToolChatService {

    private final AnthropicClient client;
    private final String model;
    private final long maxTokens;
    private final int maxToolRounds;
    private final Map<String, AgentTool> tools;
    private final ConversationStore<MessageParam> conversations;

    public ClaudeToolChatService(AnthropicClient client,
                         List<AgentTool> tools,
                         ConversationStore<MessageParam> conversations,
                         @Value("${claude.model}") String model,
                         @Value("${claude.max-tokens}") long maxTokens,
                         @Value("${claude.max-tool-rounds:3}") int maxToolRounds) {
        this.client = client;
        this.conversations = conversations;
        this.model = model;
        this.maxTokens = maxTokens;
        this.maxToolRounds = maxToolRounds;
        this.tools = tools.stream().collect(Collectors.toMap(AgentTool::name, Function.identity()));
        AiTrace.log.info("Claude tools available: {}", this.tools.keySet());
    }

    /**
     * Manual agentic loop: send the conversation, run every tool Claude asks for, send all results back
     * in one user message, and repeat until Claude stops asking for tools. {@code conversationId} null
     * starts a new conversation.
     */
    public ToolAnswer ask(String prompt, String conversationId) {
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        Conversation<MessageParam> conversation = conversations.startOrContinue(conversationId, "tools");
        try {
            return runTurn(prompt, conversation);
        } finally {
            conversations.release(conversation);
        }
    }

    private ToolAnswer runTurn(String prompt, Conversation<MessageParam> conversation) {
        // Start from the stored history: this is the whole of Claude's "memory" of the conversation.
        AiTrace.log.info("conversation {} ({} earlier message(s))", conversation.id(), conversation.messages().size());
        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .messages(conversation.messages())
                .addUserMessage(prompt);
        tools.values().forEach(tool -> params.addTool(tool.definition()));

        List<ToolCall> calls = new ArrayList<>();

        for (int round = 0; round <= maxToolRounds; round++) {
            AiTrace.log.info("round {}", round + 1);
            MessageCreateParams request = params.build();
            ClaudeTrace.request(request, tools.size());
            long start = System.nanoTime();
            Message response = client.messages().create(request);
            ClaudeTrace.response(response, System.nanoTime() - start);
            StopReason stop = response.stopReason().orElse(null);

            if (StopReason.REFUSAL.equals(stop)) {
                throw new IllegalStateException("Claude declined to answer this request.");
            }
            if (!StopReason.TOOL_USE.equals(stop)) {
                List<MessageParam> history = new ArrayList<>(request.messages());
                history.add(response.toParam());
                ClaudeChatService.saveAndLog(conversations, conversation, history);
                return new ToolAnswer(text(response), calls, conversation.id());
            }

            // Keep Claude's turn (including its tool_use blocks) in the history, then answer every call.
            params.addMessage(response);
            List<ContentBlockParam> results = new ArrayList<>();
            response.content().forEach(block -> block.toolUse().ifPresent(use -> {
                ToolCall call = run(use);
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
    }

    @SuppressWarnings("unchecked")
    private ToolCall run(ToolUseBlock use) {
        AiTrace.toolCall();
        Map<String, Object> input = use._input().convert(Map.class);
        AgentTool tool = tools.get(use.name());
        if (tool == null) {
            AiTrace.log.info("tool {} → unknown tool", use.name());
            return new ToolCall(use.name(), input, "Unknown tool: " + use.name(), true);
        }
        try {
            String output = tool.execute(input);
            AiTrace.log.info("tool {} {} → {}", use.name(), input, output);
            return new ToolCall(use.name(), input, output, false);
        } catch (IllegalArgumentException e) {
            AiTrace.log.info("tool {} {} → rejected: {}", use.name(), input, e.getMessage());
            return new ToolCall(use.name(), input, e.getMessage(), true);
        } catch (RuntimeException e) {
            AiTrace.log.warn("tool {} {} → failed", use.name(), input, e);
            return new ToolCall(use.name(), input, "Tool failed: " + e.getClass().getSimpleName(), true);
        }
    }

    private static String text(Message response) {
        return response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(textBlock -> textBlock.text())
                .collect(Collectors.joining());
    }
}
