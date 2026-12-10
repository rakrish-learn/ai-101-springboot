package com.example.ai101.ollama;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class OllamaConfig {

    /**
     * HTTP client for Ollama's own API (model details, the loaded-models limit, the lab). Built directly: Spring Boot 4 only auto-configures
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
}
