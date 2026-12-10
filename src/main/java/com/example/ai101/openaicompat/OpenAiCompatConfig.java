package com.example.ai101.openaicompat;

import com.example.ai101.conversation.ConversationLimits;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.conversation.InMemoryConversationStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;

@Configuration
public class OpenAiCompatConfig {

    /**
     * HTTP client for an OpenAI-compatible server: Ollama's /v1 on this machine by default. Sends the API key as a bearer token
     * only when one is set: Ollama needs none, hosted providers do.
     */
    @Bean
    public RestClient openAiCompatRestClient(@Value("${openaicompat.base-url}") String baseUrl,
                                             @Value("${openaicompat.api-key:}") String apiKey,
                                       @Value("${ollama.timeout:5m}") Duration timeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(timeout);
        return withApiKey(RestClient.builder().baseUrl(baseUrl).requestFactory(factory), apiKey).build();
    }

    /** Adds "Authorization: Bearer KEY" only when a key is set. */
    static RestClient.Builder withApiKey(RestClient.Builder builder, String apiKey) {
        if (apiKey != null && !apiKey.isBlank()) builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey);
        return builder;
    }

    /**
     * Conversations with the local models (/api/chat, /api/tools/chat), in the OpenAI message format. Each keeps the model it started with. Cut only
     * before a user message, so a tool call and its results stay together.
     */
    @Bean
    public ConversationStore<Map<String, Object>> localConversations(ConversationLimits limits,
                                                                     @Value("${chat.system-prompt:}") String systemPrompt) {
        return new InMemoryConversationStore<>(limits, systemPrompt, message -> "user".equals(message.get("role")),
                Clock.systemUTC());
    }
}
