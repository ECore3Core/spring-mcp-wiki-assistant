package com.example.MCPHost.service;

import com.example.MCPHost.dto.openrouter.Message;
import com.example.MCPHost.dto.openrouter.ToolDefinition;
import com.example.MCPHost.dto.openrouter.request.ChatRequest;
import com.example.MCPHost.dto.openrouter.response.ChatResponse;
import com.example.MCPHost.config.OpenRouterProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class OpenRouterService {

    private final RestClient client;
    private final OpenRouterProperties properties;

    public OpenRouterService(RestClient openRouterRestClient, OpenRouterProperties properties) {
        this.client = openRouterRestClient;
        this.properties = properties;
    }

    public Message complete(List<Message> messages, List<ToolDefinition> tools) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "OpenRouter API key is not configured");
        }
        ChatRequest request = new ChatRequest(properties.model(), messages, tools);
        try {
            ChatResponse response = client.post()
                    .uri("/chat/completions")
                    .headers(headers -> headers.setBearerAuth(properties.apiKey()))
                    .body(request)
                    .retrieve()
                    .body(ChatResponse.class);
            if (response == null || response.choices() == null || response.choices().isEmpty()
                    || response.choices().getFirst().message() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "OpenRouter returned no message");
            }
            return response.choices().getFirst().message();
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "OpenRouter request failed", ex);
        }
    }

}
