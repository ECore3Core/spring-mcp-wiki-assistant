package com.example.MCPHost.dto.openrouter.request;

import com.example.MCPHost.dto.openrouter.Message;
import com.example.MCPHost.dto.openrouter.ToolDefinition;

import java.util.List;

public record ChatRequest(String model, List<Message> messages, List<ToolDefinition> tools) {
}
