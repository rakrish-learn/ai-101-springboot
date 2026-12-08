package com.example.ai101.tools;

import java.util.Map;

/** One tool invocation made while answering, returned to the caller for transparency. Shared by all providers. */
public record ToolCall(String name, Map<String, Object> input, String output, boolean error) {}
