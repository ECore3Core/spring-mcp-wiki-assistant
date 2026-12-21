package com.example.MCPServer.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
@Slf4j
public class ServerToolTelemetry {

    private final Tracer tracer;
    private final Propagator propagator;
    private final MeterRegistry meters;

    public <T> T observe(String operation, McpSyncRequestContext context, Supplier<T> action) {
        Map<String, Object> metadata = context.requestMeta() == null ? Map.of() : context.requestMeta();
        Span span = propagator.extract(metadata,
                        (carrier, key) -> carrier.get(key) instanceof String value ? value : null)
                .name("wiki.server.tool").kind(Span.Kind.SERVER).start();
        span.tag("operation", operation);
        String requestId = identifier(metadata.get("X-Request-Id"));
        if (requestId == null) requestId = UUID.randomUUID().toString();
        String proposalId = identifier(metadata.get("X-Proposal-Id"));
        span.tag("request.id", requestId);
        if (proposalId != null) span.tag("proposal.id", proposalId);
        Timer.Sample sample = Timer.start(meters);
        long startedAt = System.nanoTime();
        String outcome = "error";
        try (var traceScope = tracer.withSpan(span);
             var requestScope = MDC.putCloseable("requestId", requestId);
             var proposalScope = MDC.putCloseable("proposalId", proposalId)) {
            log.atInfo().addKeyValue("event", "server.tool.started")
                    .addKeyValue("operation", operation).log("Server tool started");
            try {
                T result = action.get();
                outcome = "success";
                if ("add_article".equals(operation)) meters.counter("wiki.server.articles.created").increment();
                return result;
            } catch (RuntimeException ex) {
                span.error(new IllegalStateException(ex.getClass().getSimpleName()));
                log.atWarn().addKeyValue("event", "server.tool.failed").addKeyValue("operation", operation)
                        .addKeyValue("exception", ex.getClass().getSimpleName()).log("Server tool failed");
                throw ex;
            } finally {
                span.tag("outcome", outcome);
                sample.stop(Timer.builder("wiki.server.tool")
                        .tags("operation", operation, "outcome", outcome).register(meters));
                log.atInfo().addKeyValue("event", "server.tool.finished")
                        .addKeyValue("operation", operation).addKeyValue("outcome", outcome)
                        .addKeyValue("durationMs", (System.nanoTime() - startedAt) / 1_000_000)
                        .log("Server tool finished");
            }
        } finally {
            span.end();
        }
    }

    private String identifier(Object value) {
        return value instanceof String text && text.matches("[A-Za-z0-9._-]{1,64}") ? text : null;
    }
}
