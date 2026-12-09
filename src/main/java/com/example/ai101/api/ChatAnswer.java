package com.example.ai101.api;

/** A plain chat answer and the conversation it belongs to. */
public record ChatAnswer(String text, String conversationId) {}
