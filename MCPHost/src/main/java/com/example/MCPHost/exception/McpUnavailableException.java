package com.example.MCPHost.exception;

import lombok.Getter;

@Getter
public class McpUnavailableException extends RuntimeException {

    private final boolean writeOutcomeUnknown;

    public McpUnavailableException(boolean writeOutcomeUnknown, Throwable cause) {
        super("MCP connection failed", cause);
        this.writeOutcomeUnknown = writeOutcomeUnknown;
    }
}
