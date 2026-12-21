package com.example.MCPHost.dto.mcp;

import java.util.Map;

public record ToolDescription(
        String name,
        String description,
        Map<String, Object> inputSchema
) {
}
