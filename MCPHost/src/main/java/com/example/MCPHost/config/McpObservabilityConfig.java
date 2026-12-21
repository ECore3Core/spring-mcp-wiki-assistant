package com.example.MCPHost.config;

import com.example.MCPHost.observability.McpTraceContext;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.common.McpTransportContext;
import org.springframework.ai.mcp.customizer.McpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
public class McpObservabilityConfig {

    @Bean
    public McpClientCustomizer<McpClient.SyncSpec> traceContextProvider(McpTraceContext context) {
        return (name, spec) -> spec.transportContextProvider(
                () -> McpTransportContext.create(Map.of("wiki.trace.headers", context.headers())));
    }

    @Bean
    public McpClientCustomizer<HttpClientStreamableHttpTransport.Builder> traceTransportCustomizer() {
        return (name, transport) -> transport.addHttpRequestCustomizer((builder, method, uri, body, context) -> {
            if (context.get("wiki.trace.headers") instanceof Map<?, ?> headers) {
                headers.forEach((key, value) -> {
                    if (key instanceof String header && value instanceof String text) builder.setHeader(header, text);
                });
            }
        });
    }
}
