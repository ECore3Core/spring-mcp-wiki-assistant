package com.example.MCPHost.dto.mcp;

import java.util.List;

public record ToolResult(
        boolean error,
        List<String> content
) {
}
