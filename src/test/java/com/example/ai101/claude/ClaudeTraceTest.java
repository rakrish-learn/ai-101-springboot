package com.example.ai101.claude;

import com.anthropic.models.messages.MessageCreateParams;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Claude request logging works without any API call, and never includes credentials. Free. */
@ExtendWith(OutputCaptureExtension.class)
class ClaudeTraceTest {

    /** Unit tests run without Spring Boot's logging setup, so turn on DEBUG the way application.properties does. */
    @org.junit.jupiter.api.BeforeEach
    void enableDebugTrace() {
        ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("ai.trace"))
                .setLevel(ch.qos.logback.classic.Level.DEBUG);
    }

    @Test
    void logsRequestJsonButNoCredentials(CapturedOutput output) {
        MessageCreateParams params = MessageCreateParams.builder()
                .model("claude-haiku-5-5")
                .maxTokens(100)
                .addUserMessage("What is 6 * 7?")
                .build();

        ClaudeTrace.request(params, 2);

        String log = output.getAll();
        assertTrue(log.contains("→ claude claude-haiku-5-5: 1 message(s), 2 tool(s)"), log);
        assertTrue(log.contains("claude request JSON:"), log);
        assertTrue(log.contains("What is 6 * 7?"), log);
        assertTrue(log.contains("\"max_tokens\""), log);
        for (String secret : new String[]{"x-api-key", "Authorization", "sk-ant-", "ANTHROPIC_API_KEY"}) {
            assertFalse(log.contains(secret), "log must not contain " + secret);
        }
    }
}
