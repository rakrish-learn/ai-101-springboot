package com.example.ai101.openaicompat;

import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.conversation.Conversation;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.openaicompat.OpenAiCompatApi.LocalAnswer;
import com.example.ai101.openaicompat.OpenAiCompatApi.TokenUsage;
import com.example.ai101.tools.AgentTool;
import com.example.ai101.tools.ToolCall;
import com.example.ai101.tools.ToolRunner;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Chat with any installed local model through the OpenAI-compatible API, with or without tools. The model is
 * chosen per conversation ("model"; default {@code ollama.model}). Plain chat is the
 * tool loop without tools: one call. With tools: send the conversation with the tool list, run every tool the
 * model asks for, send each result back as a {@code role: "tool"} message with the call's {@code tool_call_id},
 * and repeat until it answers.
 * <p>
 * A conversation keeps the model it started with. A thinking model's reasoning is returned once and not kept
 * in the history: the next turn needs the answers, not how the model got there (and it saves tokens).
 */
@Service
public class LocalChatService {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final OpenAiCompatClient client;
    private final ToolRunner tools;
    private final List<Map<String, Object>> toolDefinitions;
    private final ConversationStore<Map<String, Object>> conversations;
    private final String defaultModel;
    private final int maxToolRounds;

    public LocalChatService(OpenAiCompatClient client, List<AgentTool> tools,
                            ConversationStore<Map<String, Object>> conversations,
                            @Value("${ollama.model}") String defaultModel,
                            @Value("${ollama.max-tool-rounds:5}") int maxToolRounds) {
        this.client = client;
        this.tools = new ToolRunner(tools);
        this.toolDefinitions = tools.stream().map(AgentTool::openAiDefinition).toList();
        this.conversations = conversations;
        this.defaultModel = defaultModel;
        this.maxToolRounds = maxToolRounds;
    }

    public String defaultModel() {
        return defaultModel;
    }

    /** One turn. No conversationId starts a new conversation, with the requested model or the default. */
    public LocalAnswer ask(ChatRequest request, boolean withTools) {
        String prompt = request.requireMessage();
        validate(request);
        long start = System.nanoTime();
        String requested = request.model() == null || request.model().isBlank() ? null : request.model().strip();
        boolean isNew = request.conversationId() == null || request.conversationId().isBlank();
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        Conversation<Map<String, Object>> conversation = conversations.startOrContinue(request.conversationId(),
                withTools ? "tools" : "chat", request.system(),
                isNew && requested == null ? defaultModel : requested);
        try {
            String model = conversation.model();
            List<Map<String, Object>> messages = new ArrayList<>(conversation.messages());
            AiTrace.log.info("conversation {} on {} ({} earlier message(s))", conversation.id(), model, messages.size());
            messages.add(OpenAiCompatApi.message("user", prompt));
            List<ToolCall> calls = new ArrayList<>();
            List<String> thinking = new ArrayList<>();
            TokenUsage usage = TokenUsage.NONE;

            int rounds = withTools ? maxToolRounds : 0;
            for (int round = 0; round <= rounds; round++) {
                if (withTools) AiTrace.log.info("round {}", round + 1);
                OpenAiCompatClient.Reply reply = client.chat(model, conversation.systemPrompt(), messages,
                        withTools ? toolDefinitions : List.of(), request.options(), request.reasoningEffort());
                OpenAiCompatApi.Message message = reply.message();
                usage = usage.plus(reply.usage());
                if (message.thinking() != null) thinking.add(message.thinking());
                messages.add(assistantMessage(message));   // without the reasoning

                if (!withTools || !message.hasToolCalls()) {
                    conversations.save(conversation, messages);
                    return new LocalAnswer(model, message.content() == null ? "" : message.content(),
                            thinking.isEmpty() ? null : String.join("\n\n---\n\n", thinking),
                            calls, usage, (System.nanoTime() - start) / 1e9, conversation.id());
                }
                int index = 0;
                for (OpenAiCompatApi.ToolCallRequest toolCall : message.tool_calls()) {
                    ToolCall call = run(toolCall);
                    calls.add(call);
                    String id = toolCall.id() != null ? toolCall.id() : "call_" + round + "_" + index;
                    index++;
                    messages.add(Map.of("role", "tool", "tool_call_id", id,
                            "content", call.error() ? "Error: " + call.output() : call.output()));
                }
            }
            // Nothing is saved when a turn fails, so the stored history never holds a half-finished turn.
            throw new IllegalStateException("Gave up: the model still wanted tools after " + maxToolRounds
                    + " tool rounds (" + (maxToolRounds + 1) + " model calls). Limit: ollama.max-tool-rounds.");
        } finally {
            conversations.release(conversation);
        }
    }

    static void validate(ChatRequest request) {
        if (request.options() != null && request.options().num_ctx() != null) {
            throw new IllegalArgumentException("'options.num_ctx' can't be set through the OpenAI-compatible API "
                    + "(the standard has no such field; hosted providers fix the context window themselves). "
                    + "The lab's context experiment sets it: POST /api/lab/context.");
        }
        if (request.reasoningEffort() != null && !OpenAiCompatClient.REASONING_EFFORTS.contains(request.reasoningEffort())) {
            throw new IllegalArgumentException("'reasoningEffort' must be one of " + OpenAiCompatClient.REASONING_EFFORTS);
        }
    }

    /** The arguments arrive as a JSON string; anything that isn't a JSON object goes back to the model as an error. */
    private ToolCall run(OpenAiCompatApi.ToolCallRequest toolCall) {
        String name = toolCall.function() == null ? "" : toolCall.function().name();
        String arguments = toolCall.function() == null ? null : toolCall.function().arguments();
        Map<String, Object> input;
        try {
            input = arguments == null || arguments.isBlank() ? Map.of() : JSON.readValue(arguments, Map.class);
        } catch (RuntimeException e) {
            AiTrace.log.info("tool {} → arguments aren't a JSON object: {}", name, arguments);
            return new ToolCall(name, Map.of("arguments", String.valueOf(arguments)),
                    "Invalid arguments: expected a JSON object", true);
        }
        return tools.run(name, input);
    }

    /** The model's turn as it goes back in the history: content and tool calls, not the reasoning. */
    private static Map<String, Object> assistantMessage(OpenAiCompatApi.Message message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", "assistant");
        m.put("content", message.content() == null ? "" : message.content());
        if (message.hasToolCalls()) {
            m.put("tool_calls", message.tool_calls().stream().map(c -> Map.of(
                    "id", c.id() == null ? "" : c.id(), "type", "function",
                    "function", Map.of("name", c.function().name(),
                            "arguments", c.function().arguments() == null ? "{}" : c.function().arguments()))).toList());
        }
        return m;
    }
}
