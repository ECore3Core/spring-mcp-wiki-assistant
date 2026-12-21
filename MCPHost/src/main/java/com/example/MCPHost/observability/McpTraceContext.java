package com.example.MCPHost.observability;

import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class McpTraceContext {

    private final Tracer tracer;
    private final Propagator propagator;

    public Map<String, String> headers() {
        Map<String, String> headers = new HashMap<>();
        if (tracer.currentSpan() != null) {
            propagator.inject(tracer.currentSpan().context(), headers, Map::put);
        }
        if (MDC.get("requestId") != null) headers.put("X-Request-Id", MDC.get("requestId"));
        if (MDC.get("proposalId") != null) headers.put("X-Proposal-Id", MDC.get("proposalId"));
        return Map.copyOf(headers);
    }

    public Map<String, Object> metadata() {
        return new HashMap<>(headers());
    }
}
