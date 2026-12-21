package com.example.MCPHost.harness;

import com.example.MCPHost.config.McpResilienceProperties;
import com.example.MCPHost.exception.McpUnavailableException;
import com.example.MCPHost.exception.McpUpstreamException;
import com.example.MCPHost.observability.WikiTelemetry;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.McpHttpClientTransportAuthorizationException;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpTransportException;
import io.modelcontextprotocol.spec.McpTransportSessionClosedException;
import io.modelcontextprotocol.spec.McpTransportSessionNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
@Slf4j
public class McpCallExecutor {

    private final McpSyncClient client;
    private final McpResilienceProperties properties;
    private final WikiTelemetry telemetry;

    public <T> T execute(String operation, boolean readOnly, Supplier<T> request) {
        return telemetry.observe("wiki.mcp.call", telemetry.toolName(operation),
                () -> executeAttempts(operation, readOnly, request), this::outcome);
    }

    private <T> T executeAttempts(String operation, boolean readOnly, Supplier<T> request) {
        int attempts = readOnly ? properties.readAttempts() : 1;
        for (int attempt = 1; ; attempt++) {
            try {
                boolean retry = attempt > 1;
                if (retry) telemetry.retry(operation);
                return telemetry.observe("wiki.mcp.attempt", telemetry.toolName(operation), () -> {
                    if (retry) client.initialize();
                    return request.get();
                }, this::outcome);
            } catch (RuntimeException ex) {
                if (!isConnectionFailure(ex)) {
                    if (hasCause(ex, McpError.class)
                            || hasCause(ex, McpHttpClientTransportAuthorizationException.class)) {
                        throw new McpUpstreamException(ex);
                    }
                    throw ex;
                }
                log.warn("MCP operation {} failed: attempt={}/{}, exception={}",
                        operation, attempt, attempts, ex.getClass().getSimpleName());
                if (attempt >= attempts) throw new McpUnavailableException(!readOnly, ex);
            }
        }
    }

    private String outcome(Object result) {
        return result instanceof McpSchema.CallToolResult toolResult && Boolean.TRUE.equals(toolResult.isError())
                ? "tool_error" : "success";
    }

    private boolean isConnectionFailure(Throwable failure) {
        if (hasCause(failure, McpError.class)
                || hasCause(failure, McpHttpClientTransportAuthorizationException.class)) return false;
        return hasCause(failure, IOException.class)
                || hasCause(failure, TimeoutException.class)
                || hasCause(failure, McpTransportException.class)
                || hasCause(failure, McpTransportSessionNotFoundException.class)
                || hasCause(failure, McpTransportSessionClosedException.class);
    }

    private boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        for (int depth = 0; failure != null && depth < 32; depth++, failure = failure.getCause()) {
            if (type.isInstance(failure)) return true;
        }
        return false;
    }
}
