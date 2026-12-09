package com.example.ai101.api;

import com.example.ai101.tools.ToolCall;

import java.util.List;

/**
 * Final answer from a tool-enabled chat, with every tool call made on the way in this turn, and the
 * conversation it belongs to. Shared by all providers.
 */
public record ToolAnswer(String text, List<ToolCall> toolCalls, String conversationId) {}
