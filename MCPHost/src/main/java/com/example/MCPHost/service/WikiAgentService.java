package com.example.MCPHost.service;

import com.example.MCPHost.dto.openrouter.Message;
import com.example.MCPHost.dto.openrouter.ToolCall;
import com.example.MCPHost.dto.openrouter.ToolDefinition;
import com.example.MCPHost.dto.wiki.AskResponse;
import com.example.MCPHost.config.OpenRouterProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class WikiAgentService {

    private static final int MAX_ROUNDS = 5;

    private final OpenRouterService openRouter;
    private final WikiMcpService wiki;
    private final ObjectMapper json;
    private final OpenRouterProperties properties;

    public AskResponse ask(String question) {
        if (question == null || question.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Question is required");
        }
        var descriptions = wiki.listTools();
        List<ToolDefinition> tools = descriptions.stream()
                .map(t -> new ToolDefinition("function",
                        new ToolDefinition.Function(t.name(), t.description(), t.inputSchema())))
                .toList();
        Set<String> allowed = descriptions.stream()
                .map(t -> t.name())
                .collect(java.util.stream.Collectors.toSet());

        List<Message> messages = new ArrayList<>();
        messages.add(Message.text("system", properties.systemPrompt()));
        messages.add(Message.text("user", question));

        for (int round = 0; round < MAX_ROUNDS; round++) {
            Message reply = openRouter.complete(messages, tools);
            if (reply.toolCalls() == null || reply.toolCalls().isEmpty()) {
                if (reply.content() == null || reply.content().isBlank()) {
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Model returned no answer");
                }
                return new AskResponse(question, reply.content());
            }
            messages.add(reply);
            for (ToolCall call : reply.toolCalls()) {
                if (call.id() == null || call.function() == null || call.function().name() == null) {
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid tool call");
                }
                String result = execute(call.function(), allowed);
                messages.add(Message.toolResult(call.id(), result));
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Tool calling limit reached");
    }

    private String execute(ToolCall.Function function, Set<String> allowed) {
        if (!allowed.contains(function.name())) {
            return json.writeValueAsString(Map.of("error", "Unknown tool"));
        }
        Map<String, Object> arguments;
        try {
            arguments = json.readValue(function.arguments(), new TypeReference<Map<String, Object>>() {});
            if (arguments == null) throw new IllegalArgumentException("Arguments must be an object");
        } catch (RuntimeException ex) {
            return json.writeValueAsString(Map.of("error", "Invalid JSON arguments"));
        }
        try {
            return json.writeValueAsString(wiki.invoke(function.name(), arguments));
        } catch (IllegalArgumentException ex) {
            return json.writeValueAsString(Map.of("error", ex.getMessage()));
        }
    }
}
