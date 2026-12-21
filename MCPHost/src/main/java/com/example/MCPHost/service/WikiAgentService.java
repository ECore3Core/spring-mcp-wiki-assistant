package com.example.MCPHost.service;

import com.example.MCPHost.dto.openrouter.Message;
import com.example.MCPHost.dto.openrouter.ToolCall;
import com.example.MCPHost.dto.openrouter.ToolDefinition;
import com.example.MCPHost.dto.wiki.AskResponse;
import com.example.MCPHost.config.OpenRouterProperties;
import com.example.MCPHost.config.AgentProperties;
import com.example.MCPHost.harness.AgentRunBudget;
import com.example.MCPHost.harness.ToolPolicy;
import com.example.MCPHost.dto.wiki.ArticleCreateRequest;
import com.example.MCPHost.dto.harness.ToolExecutionResult;
import com.example.MCPHost.exception.InvalidModelResponseException;
import com.example.MCPHost.exception.InvalidQuestionException;
import com.example.MCPHost.observability.WikiTelemetry;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class WikiAgentService {

    private final OpenRouterService openRouter;
    private final WikiMcpService wiki;
    private final ObjectMapper json;
    private final OpenRouterProperties properties;
    private final AgentProperties agentProperties;
    private final ToolPolicy toolPolicy;
    private final Validator validator;
    private final WikiTelemetry telemetry;

    public AskResponse ask(String question) {
        return telemetry.observe("wiki.agent.run", "ask", () -> run(question),
                result -> result.proposedArticle() == null ? "success" : "proposal");
    }

    private AskResponse run(String question) {
        if (question == null || question.isBlank()) {
            throw new InvalidQuestionException();
        }
        AgentRunBudget budget = new AgentRunBudget(agentProperties);
        int round = 0;
        var descriptions = wiki.listTools().stream()
                .filter(tool -> toolPolicy.isAllowed(tool.name()))
                .toList();
        budget.checkTime();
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

        while (true) {
            budget.beforeModelCall();
            round++;
            log.atInfo().addKeyValue("event", "agent.round.started")
                    .addKeyValue("round", round).log("Agent round started");
            Message reply = openRouter.complete(messages, tools);
            budget.checkTime();
            log.atInfo().addKeyValue("event", "agent.model.response")
                    .addKeyValue("round", round)
                    .addKeyValue("toolCalls", reply.toolCalls() == null ? 0 : reply.toolCalls().size())
                    .addKeyValue("hasText", reply.content() != null && !reply.content().isBlank())
                    .log("Model response received");
            if (reply.toolCalls() == null || reply.toolCalls().isEmpty()) {
                if (reply.content() == null || reply.content().isBlank()) {
                    log.warn("Model returned neither text nor tool calls");
                    throw new InvalidModelResponseException("Model returned no answer");
                }
                return new AskResponse(question, reply.content(), null, null);
            }
            budget.checkToolBatch(reply.toolCalls().size());
            for (ToolCall call : reply.toolCalls()) {
                if (call == null || call.id() == null || call.function() == null
                        || call.function().name() == null) {
                    log.warn("Model returned invalid tool call metadata");
                    throw new InvalidModelResponseException("Invalid tool call");
                }
            }
            messages.add(reply);
            for (ToolCall call : reply.toolCalls()) {
                budget.beforeToolCall();
                ToolExecutionResult result = execute(call.function(), allowed);
                budget.checkTime();
                if (result.proposedArticle() != null) {
                    String proposalId = UUID.randomUUID().toString();
                    try (var scope = MDC.putCloseable("proposalId", proposalId)) {
                        telemetry.articleAction("proposed");
                        return new AskResponse(question,
                                "Подготовлен черновик. Проверьте содержимое и подтвердите создание статьи. "
                                        + "Статья пока не сохранена. За один вопрос предлагается одна статья.",
                                result.proposedArticle(), proposalId);
                    }
                }
                messages.add(Message.toolResult(call.id(), result.content()));
            }
        }
    }

    private ToolExecutionResult execute(ToolCall.Function function, Set<String> allowed) {
        return telemetry.observe("wiki.agent.tool", telemetry.toolName(function.name()),
                () -> executeTool(function, allowed), ToolExecutionResult::outcome);
    }

    private ToolExecutionResult executeTool(ToolCall.Function function, Set<String> allowed) {
        if (!allowed.contains(function.name()) || !toolPolicy.isAllowed(function.name())) {
            return toolError("Tool is unknown or disabled by host policy");
        }
        if (function.arguments() == null || function.arguments().isBlank()) {
            return toolError("Arguments must be a JSON object");
        }
        Map<String, Object> arguments;
        try {
            arguments = json.readValue(function.arguments(), new TypeReference<Map<String, Object>>() {});
            if (arguments == null) return toolError("Arguments must be an object");
        } catch (JacksonException ex) {
            return toolError("Invalid JSON arguments");
        }
        try {
            if (toolPolicy.requiresConfirmation(function.name())) {
                if (!arguments.keySet().equals(Set.of("id", "title", "content"))
                        || arguments.values().stream().anyMatch(value -> !(value instanceof String))) {
                    return toolError("Expected string id, title and content");
                }
                ArticleCreateRequest article = new ArticleCreateRequest((String) arguments.get("id"),
                        (String) arguments.get("title"), (String) arguments.get("content"));
                if (!validator.validate(article).isEmpty()) {
                    return toolError("Invalid article: use a lowercase hyphenated ID, a single-line title and non-empty content");
                }
                return new ToolExecutionResult(null, article, "awaiting_confirmation");
            }
            var result = wiki.invoke(function.name(), arguments);
            return new ToolExecutionResult(json.writeValueAsString(result), null,
                    result.error() ? "tool_error" : "success");
        } catch (IllegalArgumentException ex) {
            return toolError(ex.getMessage());
        }
    }

    private ToolExecutionResult toolError(String message) {
        return new ToolExecutionResult(json.writeValueAsString(Map.of("error", message)), null, "tool_error");
    }
}
