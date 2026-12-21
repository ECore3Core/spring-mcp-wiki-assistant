package com.example.MCPHost.dto.openrouter;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record Message(
        String role,
        String content,
        @JsonProperty("tool_calls") List<ToolCall> toolCalls,
        @JsonProperty("tool_call_id") String toolCallId,
        @JsonProperty("reasoning_details") Object reasoningDetails
) {
    public static Message text(String role, String content) {
        return new Message(role, content, null, null, null);
    }

    public static Message toolResult(String id, String content) {
        return new Message("tool", content, null, id, null);
    }
}
