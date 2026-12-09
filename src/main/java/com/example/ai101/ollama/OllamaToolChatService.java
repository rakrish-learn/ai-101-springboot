package com.example.ai101.ollama;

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
 * Tool-use loop for a local model: send the conversation with the tool list, run every tool the model asks
 * for, append each result as a {@code role: "tool"} message, and repeat until it answers without tool calls.
 * Same tools as the Claude version; only the message format differs.
 */
@Service
public class OllamaToolChatService {

    private final OllamaClient ollama;
    private final ToolRunner tools;
    private final List<Map<String, Object>> toolDefinitions;
    private final ConversationStore<Map<String, Object>> conversations;
    private final int maxToolRounds;

    public OllamaToolChatService(OllamaClient ollama,
                                 List<AgentTool> tools,
                                 ConversationStore<Map<String, Object>> conversations,
                                 @Value("${ollama.max-tool-rounds:5}") int maxToolRounds) {
        this.ollama = ollama;
        this.tools = new ToolRunner(tools);
        this.toolDefinitions = tools.stream().map(AgentTool::ollamaDefinition).toList();
        this.conversations = conversations;
        this.maxToolRounds = maxToolRounds;
    }

    /** One turn. No conversationId starts a new conversation. */
    public ToolAnswer ask(ChatRequest request) {
        String prompt = request.requireMessage();
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        Conversation<Map<String, Object>> conversation =
                conversations.startOrContinue(request.conversationId(), "tools", request.system());
        try {
            // Start from the stored history: this is the whole of the model's "memory".
            List<Map<String, Object>> messages = new ArrayList<>(conversation.messages());
            AiTrace.log.info("conversation {} ({} earlier message(s))", conversation.id(), messages.size());
            messages.add(Map.of("role", "user", "content", prompt));
            List<ToolCall> calls = new ArrayList<>();

            for (int round = 0; round <= maxToolRounds; round++) {
                AiTrace.log.info("round {}", round + 1);
                OllamaClient.OllamaMessage reply = ollama.chat(conversation.systemPrompt(), messages, toolDefinitions, request.options());
                messages.add(reply.toRequest());

                // No tool calls: this is the final answer.
                if (!reply.hasToolCalls()) {
                    conversations.save(conversation, messages);
                    return new ToolAnswer(reply.content(), calls, conversation.id());
                }

                // Run each requested tool and add its result as a role "tool" message, then ask again.
                for (OllamaClient.OllamaToolCall toolCall : reply.tool_calls()) {
                    ToolCall call = tools.run(toolCall.function().name(), toolCall.function().arguments());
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
}
