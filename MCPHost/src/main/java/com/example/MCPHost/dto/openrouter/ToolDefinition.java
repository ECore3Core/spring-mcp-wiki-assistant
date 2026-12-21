package com.example.MCPHost.dto.openrouter;

import java.util.Map;

public record ToolDefinition(String type, Function function) {
    public record Function(String name, String description, Map<String, Object> parameters) {}
}
