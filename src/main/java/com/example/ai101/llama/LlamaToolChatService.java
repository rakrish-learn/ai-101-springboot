package com.example.ai101.llama;

import com.example.ai101.tools.AgentTool;
import com.example.ai101.tools.ToolAnswer;
import com.example.ai101.tools.ToolCall;
import com.example.ai101.conversation.Conversation;
import com.example.ai101.conversation.ConversationStore;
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
    private final ConversationStore<Map<String, Object>> conversations;

    public LlamaToolChatService(OllamaClient ollama,
                                List<AgentTool> tools,
                                ConversationStore<Map<String, Object>> conversations,
                                @Value("${ollama.max-tool-rounds:5}") int maxToolRounds) {
        this.ollama = ollama;
        this.conversations = conversations;
        this.maxToolRounds = maxToolRounds;
        this.tools = tools.stream().collect(Collectors.toMap(AgentTool::name, Function.identity()));
        this.toolDefinitions = tools.stream().map(AgentTool::llamaDefinition).toList();
    }

    /** One turn. {@code conversationId} null starts a new conversation. */
    public ToolAnswer ask(String prompt, String conversationId) {
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        Conversation<Map<String, Object>> conversation = conversations.startOrContinue(conversationId, "tools");
        try {
            // Start from the stored history: this is the whole of the model's "memory".
            List<Map<String, Object>> messages = new ArrayList<>(conversation.messages());
            AiTrace.log.info("conversation {} ({} earlier message(s))", conversation.id(), messages.size());
            messages.add(Map.of("role", "user", "content", prompt));
            List<ToolCall> calls = new ArrayList<>();

            for (int round = 0; round <= maxToolRounds; round++) {
                AiTrace.log.info("round {}", round + 1);
                OllamaClient.OllamaMessage reply = ollama.chat(messages, toolDefinitions);
                messages.add(reply.toRequest());
                if (!reply.hasToolCalls()) {
                    LlamaChatService.saveAndLog(conversations, conversation, messages);
                    return new ToolAnswer(reply.content(), calls, conversation.id());
                }
                for (OllamaClient.OllamaToolCall toolCall : reply.tool_calls()) {
                    ToolCall call = run(toolCall.function());
                    calls.add(call);
                    String content = call.error() ? "Error: " + call.output() : call.output();
                    messages.add(Map.of("role", "tool", "tool_name", call.name(), "content", content));
                }
            }
            // Nothing is saved when a turn fails, so the stored history never holds a half-finished turn.
            throw new IllegalStateException("Gave up: the model still wanted tools after " + maxToolRounds
                    + " tool rounds (" + (maxToolRounds + 1) + " model calls). Limit: ollama.max-tool-rounds.");
        } finally {
            conversations.release(conversation);
        }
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
