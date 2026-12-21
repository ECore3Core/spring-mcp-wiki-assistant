package com.example.MCPHost.service;

import com.example.MCPHost.dto.openrouter.Message;
import com.example.MCPHost.dto.openrouter.ToolDefinition;
import com.example.MCPHost.dto.openrouter.request.ChatRequest;
import com.example.MCPHost.dto.openrouter.response.ChatResponse;
import com.example.MCPHost.config.OpenRouterProperties;
import com.example.MCPHost.observability.WikiTelemetry;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class OpenRouterService {

    private final RestClient client;
    private final OpenRouterProperties properties;
    private final WikiTelemetry telemetry;

    public Message complete(List<Message> messages, List<ToolDefinition> tools) {
        return telemetry.observe("wiki.model.complete", "openrouter", () -> request(messages, tools),
                result -> "success");
    }

    private Message request(List<Message> messages, List<ToolDefinition> tools) {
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
                log.warn("OpenRouter response contains no message");
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "OpenRouter returned no message");
            }
            return response.choices().getFirst().message();
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            log.warn("OpenRouter request failed: upstream HTTP {}", status);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "OpenRouter returned HTTP " + status, ex);
        } catch (RestClientException ex) {
            log.warn("OpenRouter request failed: {}", ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "OpenRouter transport or response decoding failed", ex);
        }
    }

}
