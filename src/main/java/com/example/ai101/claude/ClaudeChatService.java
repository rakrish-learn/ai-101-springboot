package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.stream.Collectors;

@Service
public class ClaudeChatService {

    private final AnthropicClient client;
    private final String model;
    private final long maxTokens;

    public ClaudeChatService(AnthropicClient client,
                         @Value("${claude.model}") String model,
                         @Value("${claude.max-tokens}") long maxTokens) {
        this.client = client;
        this.model = model;
        this.maxTokens = maxTokens;
    }

    public String ask(String prompt) {
        AiTrace.log.info("user: {}", AiTrace.preview(prompt));
        MessageCreateParams params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .addUserMessage(prompt)
                .build();

        ClaudeTrace.request(params, 0);
        long start = System.nanoTime();
        Message response = client.messages().create(params);
        ClaudeTrace.response(response, System.nanoTime() - start);

        if (response.stopReason().map(StopReason.REFUSAL::equals).orElse(false)) {
            throw new IllegalStateException("Claude declined to answer this request.");
        }

        return response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(textBlock -> textBlock.text())
                .collect(Collectors.joining());
    }
}
