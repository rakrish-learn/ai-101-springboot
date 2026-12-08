package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;
import com.example.ai101.tools.AgentTool;
import com.example.ai101.tools.ToolAnswer;
import com.example.ai101.tools.ToolCall;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ClaudeToolChatService {

    private static final Logger log = LoggerFactory.getLogger(ClaudeToolChatService.class);

    private final AnthropicClient client;
    private final String model;
    private final long maxTokens;
    private final int maxToolRounds;
    private final Map<String, AgentTool> tools;

    public ClaudeToolChatService(AnthropicClient client,
                         List<AgentTool> tools,
                         @Value("${claude.model}") String model,
                         @Value("${claude.max-tokens}") long maxTokens,
                         @Value("${claude.max-tool-rounds:10}") int maxToolRounds) {
        this.client = client;
        this.model = model;
        this.maxTokens = maxTokens;
        this.maxToolRounds = maxToolRounds;
        this.tools = tools.stream().collect(Collectors.toMap(AgentTool::name, Function.identity()));
        log.info("Claude tools available: {}", this.tools.keySet());
    }

    /**
     * Manual agentic loop: send the conversation, run every tool Claude asks for, send all results back
     * in one user message, and repeat until Claude stops asking for tools.
     */
    public ToolAnswer ask(String prompt) {
        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .addUserMessage(prompt);
        tools.values().forEach(tool -> params.addTool(tool.definition()));

        List<ToolCall> calls = new ArrayList<>();

        for (int round = 0; round <= maxToolRounds; round++) {
            Message response = client.messages().create(params.build());
            StopReason stop = response.stopReason().orElse(null);

            if (StopReason.REFUSAL.equals(stop)) {
                throw new IllegalStateException("Claude declined to answer this request.");
            }
            if (!StopReason.TOOL_USE.equals(stop)) {
                return new ToolAnswer(text(response), calls);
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

        throw new IllegalStateException("Gave up after " + maxToolRounds + " rounds of tool calls.");
    }

    @SuppressWarnings("unchecked")
    private ToolCall run(ToolUseBlock use) {
        Map<String, Object> input = use._input().convert(Map.class);
        AgentTool tool = tools.get(use.name());
        if (tool == null) {
            return new ToolCall(use.name(), input, "Unknown tool: " + use.name(), true);
        }
        try {
            String output = tool.execute(input);
            log.info("Tool {} {} -> {}", use.name(), input, output);
            return new ToolCall(use.name(), input, output, false);
        } catch (IllegalArgumentException e) {
            log.info("Tool {} {} rejected input: {}", use.name(), input, e.getMessage());
            return new ToolCall(use.name(), input, e.getMessage(), true);
        } catch (RuntimeException e) {
            log.warn("Tool {} {} failed", use.name(), input, e);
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
