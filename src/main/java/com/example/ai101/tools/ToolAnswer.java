package com.example.ai101.tools;

import java.util.List;

/** Final answer from a tool-enabled chat, with every tool call made on the way. Shared by all providers. */
public record ToolAnswer(String text, List<ToolCall> toolCalls) {}
