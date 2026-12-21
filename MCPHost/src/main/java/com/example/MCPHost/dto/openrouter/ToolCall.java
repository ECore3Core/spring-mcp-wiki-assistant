package com.example.MCPHost.dto.openrouter;

public record ToolCall(String id, String type, Function function) {
    public record Function(String name, String arguments) {}
}
