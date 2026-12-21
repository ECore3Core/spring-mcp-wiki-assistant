package com.example.MCPHost.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "openrouter")
public record OpenRouterProperties(
        String baseUrl,
        String apiKey,
        String model,
        String systemPrompt
) {
}
