package com.example.MCPHost.exception;

public class McpUpstreamException extends RuntimeException {

    public McpUpstreamException(Throwable cause) {
        super("MCP server returned a protocol error", cause);
    }
}
