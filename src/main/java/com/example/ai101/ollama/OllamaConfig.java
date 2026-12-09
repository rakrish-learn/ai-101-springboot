package com.example.ai101.ollama;

import com.example.ai101.conversation.ConversationLimits;
import com.example.ai101.conversation.ConversationStore;
import com.example.ai101.conversation.InMemoryConversationStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;

@Configuration
public class OllamaConfig {

    /**
     * HTTP client pointed at the local Ollama server. Built directly: Spring Boot 4 only auto-configures
     * RestClient.Builder with the extra spring-boot-restclient module, which this app doesn't need.
     */
    @Bean
    public RestClient ollamaRestClient(@Value("${ollama.base-url}") String baseUrl,
                                       @Value("${ollama.timeout:5m}") Duration timeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(timeout); // local models can take a while on long answers
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    /**
     * Conversations for the local models, in Ollama's message format. History is only cut before a
     * {@code role: "user"} message, so a tool call and its {@code role: "tool"} result stay together.
     */
    @Bean
    public ConversationStore<Map<String, Object>> ollamaConversations(ConversationLimits limits,
                                                                    @Value("${chat.system-prompt:}") String systemPrompt) {
        return new InMemoryConversationStore<>(limits, systemPrompt, message -> "user".equals(message.get("role")),
                Clock.systemUTC());
    }
}
