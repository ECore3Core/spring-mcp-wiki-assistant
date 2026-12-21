package com.example.MCPHost.harness;

import com.example.MCPHost.config.McpResilienceProperties;
import com.example.MCPHost.exception.McpUnavailableException;
import com.example.MCPHost.exception.McpUpstreamException;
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

    public <T> T execute(String operation, boolean readOnly, Supplier<T> request) {
        int attempts = readOnly ? properties.readAttempts() : 1;
        for (int attempt = 1; ; attempt++) {
            try {
                // The SDK handles invalidation and initialization of a lost session.
                // Join its initialization before retrying instead of replacing a shared client.
                if (attempt > 1) client.initialize();
                return request.get();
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
        // Bound traversal in case a library constructs a cyclic cause chain.
        for (int depth = 0; failure != null && depth < 32; depth++, failure = failure.getCause()) {
            if (type.isInstance(failure)) return true;
        }
        return false;
    }
}
