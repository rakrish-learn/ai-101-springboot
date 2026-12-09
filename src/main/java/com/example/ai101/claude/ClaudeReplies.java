package com.example.ai101.claude;

import com.anthropic.models.messages.Message;

import java.util.stream.Collectors;

/** Helpers for reading Claude's replies. */
final class ClaudeReplies {

    private ClaudeReplies() {}

    /** The reply's text. A reply is a list of content blocks; only the text blocks are joined. */
    static String text(Message response) {
        return response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(textBlock -> textBlock.text())
                .collect(Collectors.joining());
    }
}
