package com.example.ai101.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.models.messages.MessageCountTokensParams;
import com.example.ai101.trace.AiTrace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Counts Claude tokens with Anthropic's count_tokens endpoint. Free (no model runs, nothing is billed; it has
 * its own per-minute limit), but it needs an API key.
 * <p>
 * The endpoint counts a whole request, and every message carries a few framing tokens (about 8 here). To count
 * only the text, this measures that framing once - a message of just "x", one token - and subtracts it.
 */
@Component
public class ClaudeTokenCounter {

    private final AnthropicClient client;
    private final String model;
    private volatile Long framing;

    public ClaudeTokenCounter(AnthropicClient client, @Value("${claude.model}") String model) {
        this.client = client;
        this.model = model;
    }

    public String model() {
        return model;
    }

    /** The tokens of {@code text} alone, without the message framing. */
    public long count(String text) {
        if (framing == null) framing = countMessage("x") - 1;
        return Math.max(0, countMessage(text) - framing);
    }

    private long countMessage(String text) {
        AiTrace.log.info("→ claude count_tokens {} (free)", model);
        long tokens = client.messages().countTokens(MessageCountTokensParams.builder()
                .model(model)
                .addUserMessage(text)
                .build()).inputTokens();
        AiTrace.log.info("← claude count_tokens: {} token(s), including the message framing", tokens);
        return tokens;
    }
}
