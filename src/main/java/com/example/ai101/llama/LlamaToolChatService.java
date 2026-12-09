package com.example.ai101.llama;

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

/**
 * Tool-use loop for local Llama: send the conversation with the tool list, run every tool the model asks for,
 * append each result as a {@code role: "tool"} message, and repeat until it answers without tool calls.
 * Same tools as the Claude version; only the message format differs.
 */
@Service
public class LlamaToolChatService {

    private final OllamaClient ollama;
    private final int maxToolRounds;
    private final Map<String, AgentTool> tools;
    private final List<Map<String, Object>> toolDefinitions;

    public LlamaToolChatService(OllamaClient ollama,
                                List<AgentTool> tools,
                                @Value("${ollama.max-tool-rounds:5}") int maxToolRounds) {
        this.ollama = ollama;
        this.maxToolRounds = maxToolRounds;
        this.tools = tools.stream().collect(Collectors.toMap(AgentTool::name, Function.identity()));
        this.toolDefinitions = tools.stream().map(AgentTool::llamaDefinition).toList();
    }

    public ToolAnswer ask(String prompt) {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "user", "content", prompt));
        List<ToolCall> calls = new ArrayList<>();
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));

        for (int round = 0; round <= maxToolRounds; round++) {
            AiTrace.log.info("round {}", round + 1);
            OllamaClient.OllamaMessage reply = ollama.chat(messages, toolDefinitions);
            if (!reply.hasToolCalls()) {
                return new ToolAnswer(reply.content(), calls);
            }

            messages.add(reply.toRequest());
            for (OllamaClient.OllamaToolCall toolCall : reply.tool_calls()) {
                ToolCall call = run(toolCall.function());
                calls.add(call);
                String content = call.error() ? "Error: " + call.output() : call.output();
                messages.add(Map.of("role", "tool", "tool_name", call.name(), "content", content));
            }
        }

        throw new IllegalStateException("Gave up: the model still wanted tools after " + maxToolRounds
                + " tool rounds (" + (maxToolRounds + 1) + " model calls). Limit: ollama.max-tool-rounds.");
    }

    public String model() {
        return ollama.model();
    }

    private ToolCall run(OllamaClient.OllamaFunction fn) {
        AiTrace.toolCall();
        Map<String, Object> input = fn.arguments() == null ? Map.of() : fn.arguments();
        AgentTool tool = tools.get(fn.name());
        if (tool == null) {
            AiTrace.log.info("tool {} → unknown tool", fn.name());
            return new ToolCall(fn.name(), input, "Unknown tool: " + fn.name(), true);
        }
        try {
            String output = tool.execute(input);
            AiTrace.log.info("tool {} {} → {}", fn.name(), input, output);
            return new ToolCall(fn.name(), input, output, false);
        } catch (IllegalArgumentException e) {
            AiTrace.log.info("tool {} {} → rejected: {}", fn.name(), input, e.getMessage());
            return new ToolCall(fn.name(), input, e.getMessage(), true);
        } catch (RuntimeException e) {
            AiTrace.log.warn("tool {} {} → failed", fn.name(), input, e);
            return new ToolCall(fn.name(), input, "Tool failed: " + e.getClass().getSimpleName(), true);
        }
    }
}
