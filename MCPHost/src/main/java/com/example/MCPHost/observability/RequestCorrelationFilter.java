package com.example.MCPHost.observability;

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
public class RequestCorrelationFilter extends OncePerRequestFilter {

    private final Tracer tracer;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/wiki");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = validId(request.getHeader("X-Request-Id"));
        if (requestId == null) requestId = UUID.randomUUID().toString();
        String proposalId = validId(request.getHeader("X-Proposal-Id"));
        request.setAttribute("requestId", requestId);
        response.setHeader("X-Request-Id", requestId);
        if (tracer.currentSpan() != null) {
            tracer.currentSpan().tag("request.id", requestId);
            if (proposalId != null) tracer.currentSpan().tag("proposal.id", proposalId);
            response.setHeader("X-Trace-Id", tracer.currentSpan().context().traceId());
        }
        long startedAt = System.nanoTime();
        try (var requestScope = MDC.putCloseable("requestId", requestId);
             var proposalScope = MDC.putCloseable("proposalId", proposalId)) {
            log.atInfo().addKeyValue("event", "http.request.started")
                    .addKeyValue("method", request.getMethod()).log("Wiki HTTP request started");
            try {
                chain.doFilter(request, response);
            } finally {
                log.atInfo().addKeyValue("event", "http.request.finished")
                        .addKeyValue("status", response.getStatus())
                        .addKeyValue("durationMs", (System.nanoTime() - startedAt) / 1_000_000)
                        .log("Wiki HTTP request finished");
            }
        }
    }

    private String validId(String value) {
        return value != null && value.matches("[A-Za-z0-9._-]{1,64}") ? value : null;
    }
}
