package com.example.ai101.claude;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.example.ai101.trace.AiTrace;

import java.util.stream.Collectors;

/**
 * Logs Claude traffic through {@link AiTrace}. Uses the Anthropic SDK's own JSON mapper, so the logged JSON
 * is what the SDK sends and receives. The API key travels in a header and is never logged.
 */
final class ClaudeTrace {

    private ClaudeTrace() {}

    static void request(MessageCreateParams params, int toolCount) {
        AiTrace.modelCall();
        AiTrace.log.info("→ claude {}: {} message(s){}{}", params.model().asString(), params.messages().size(),
                params.system().isPresent() ? " + system prompt" : "",
                toolCount > 0 ? ", " + toolCount + " tool(s)" : "");
        AiTrace.debugJson("claude request JSON:", () -> json(params._body()));
    }

    static void response(Message response, long nanos) {
        String what = response.content().stream()
                .map(block -> block.toolUse()
                        .map(use -> "tool call " + use.name() + " " + use._input())
                        .orElseGet(() -> block.text().map(t -> "text " + AiTrace.preview(t.text())).orElse("other block")))
                .collect(Collectors.joining(", "));
        AiTrace.log.info("← claude [{}]: {} (tokens in {} / out {}, {})",
                response.stopReason().map(Object::toString).orElse("?"), what,
                response.usage().inputTokens(), response.usage().outputTokens(), AiTrace.seconds(nanos));
        AiTrace.debugJson("claude response JSON:", () -> json(response));
    }

    private static String json(Object value) {
        try {
            return ObjectMappers.jsonMapper().writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (Exception e) {
            return "(could not write JSON: " + e.getMessage() + ")";
        }
    }
}
