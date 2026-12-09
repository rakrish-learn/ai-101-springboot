package com.example.ai101.tools;

import com.example.ai101.trace.AiTrace;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs the tools a model asks for. Shared by every provider's tool loop, so each loop only deals with its
 * provider's message format.
 * <p>
 * It never throws: unknown tools, bad input and tool crashes all become an error result, which goes back to
 * the model so it can correct itself.
 */
public final class ToolRunner {

    private final Map<String, AgentTool> tools;

    public ToolRunner(List<AgentTool> tools) {
        this.tools = tools.stream().collect(Collectors.toMap(AgentTool::name, Function.identity()));
    }

    /** All tools, to offer to the model. */
    public Collection<AgentTool> tools() {
        return tools.values();
    }

    public ToolCall run(String name, Map<String, Object> input) {
        AiTrace.toolCall();
        Map<String, Object> args = input == null ? Map.of() : input;
        AgentTool tool = tools.get(name);
        if (tool == null) {
            AiTrace.log.info("tool {} → unknown tool", name);
            return new ToolCall(name, args, "Unknown tool: " + name, true);
        }
        try {
            String output = tool.execute(args);
            AiTrace.log.info("tool {} {} → {}", name, args, output);
            return new ToolCall(name, args, output, false);
        } catch (IllegalArgumentException e) {
            AiTrace.log.info("tool {} {} → rejected: {}", name, args, e.getMessage());
            return new ToolCall(name, args, e.getMessage(), true);
        } catch (RuntimeException e) {
            AiTrace.log.warn("tool {} {} → failed", name, args, e);
            return new ToolCall(name, args, "Tool failed: " + e.getClass().getSimpleName(), true);
        }
    }
}
