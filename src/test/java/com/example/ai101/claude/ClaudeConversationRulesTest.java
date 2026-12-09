package com.example.ai101.claude;

import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.ToolResultBlockParam;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Claude history is only cut before a message the user typed, never before a tool result. No API calls. */
class ClaudeConversationRulesTest {

    @Test
    void userTextStartsATurnButToolResultsDoNot() {
        MessageParam typed = MessageParam.ofUser("What is 6 * 7?");
        MessageParam toolResult = MessageParam.ofUserOfContentBlockParams(List.of(ContentBlockParam.ofToolResult(
                ToolResultBlockParam.builder().toolUseId("toolu_1").content("42").build())));
        MessageParam assistant = MessageParam.ofAssistant("42");

        assertTrue(ClaudeConfig.startsUserTurn(typed));
        assertFalse(ClaudeConfig.startsUserTurn(toolResult));
        assertFalse(ClaudeConfig.startsUserTurn(assistant));
    }
}
