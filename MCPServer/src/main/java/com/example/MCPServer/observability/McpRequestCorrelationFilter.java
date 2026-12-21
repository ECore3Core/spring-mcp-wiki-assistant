package com.example.MCPServer.observability;

import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
@Slf4j
public class McpRequestCorrelationFilter extends OncePerRequestFilter {

    private final Tracer tracer;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().equals("/mcp") || !request.getMethod().equals("POST");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader("X-Request-Id");
        String requestId = incoming != null && incoming.matches("[A-Za-z0-9._-]{1,64}")
                ? incoming : UUID.randomUUID().toString();
        response.setHeader("X-Request-Id", requestId);
        if (tracer.currentSpan() != null) {
            tracer.currentSpan().tag("request.id", requestId);
            response.setHeader("X-Trace-Id", tracer.currentSpan().context().traceId());
        }
        try (var scope = MDC.putCloseable("requestId", requestId)) {
            log.atInfo().addKeyValue("event", "mcp.http.received").log("MCP HTTP request received");
            chain.doFilter(request, response);
        }
    }
}
