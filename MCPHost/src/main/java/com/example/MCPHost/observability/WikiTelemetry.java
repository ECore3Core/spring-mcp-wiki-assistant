package com.example.MCPHost.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.util.function.Function;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
@Slf4j
public class WikiTelemetry {

    private final ObservationRegistry observations;
    private final MeterRegistry meters;

    public <T> T observe(String name, String operation, Supplier<T> action, Function<T, String> outcomeOf) {
        Observation observation = Observation.createNotStarted(name, observations)
                .lowCardinalityKeyValue("operation", operation);
        if (MDC.get("requestId") != null) observation.highCardinalityKeyValue("request.id", MDC.get("requestId"));
        if (MDC.get("proposalId") != null) observation.highCardinalityKeyValue("proposal.id", MDC.get("proposalId"));
        observation.start();
        long startedAt = System.nanoTime();
        String outcome = "error";
        try (var scope = observation.openScope()) {
            log.atInfo().addKeyValue("event", name + ".started")
                    .addKeyValue("operation", operation).log("Operation started");
            try {
                T result = action.get();
                outcome = outcomeOf.apply(result);
                if ("tool_error".equals(outcome) || "error".equals(outcome)) {
                    observation.error(new IllegalStateException("Operation returned an error result"));
                }
                return result;
            } catch (RuntimeException ex) {
                observation.error(new IllegalStateException(ex.getClass().getSimpleName()));
                log.atWarn().addKeyValue("event", name + ".failed").addKeyValue("operation", operation)
                        .addKeyValue("exception", ex.getClass().getSimpleName()).log("Operation failed");
                throw ex;
            } finally {
                observation.lowCardinalityKeyValue("outcome", outcome);
                log.atInfo().addKeyValue("event", name + ".finished")
                        .addKeyValue("operation", operation).addKeyValue("outcome", outcome)
                        .addKeyValue("durationMs", (System.nanoTime() - startedAt) / 1_000_000)
                        .log("Operation finished");
            }
        } finally {
            observation.stop();
        }
    }

    public String toolName(String name) {
        if (name == null) return "unknown";
        return switch (name) {
            case "list_tools", "list_articles", "get_article", "search_articles", "add_article" -> name;
            default -> "unknown";
        };
    }

    public void retry(String operation) {
        meters.counter("wiki.mcp.retries", "operation", toolName(operation)).increment();
        log.atInfo().addKeyValue("event", "mcp.retry.started")
                .addKeyValue("operation", toolName(operation)).log("MCP read retry started");
    }

    public void articleAction(String action) {
        Observation current = observations.getCurrentObservation();
        if (current != null && MDC.get("proposalId") != null) {
            current.highCardinalityKeyValue("proposal.id", MDC.get("proposalId"));
        }
        meters.counter("wiki.article.actions", "action", action).increment();
        log.atInfo().addKeyValue("event", "article." + action).log("Article action");
    }

    public void limit(String type) {
        meters.counter("wiki.agent.limits", "type", type).increment();
    }
}
