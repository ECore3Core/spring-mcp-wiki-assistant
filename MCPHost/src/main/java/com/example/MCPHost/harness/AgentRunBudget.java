package com.example.MCPHost.harness;

import com.example.MCPHost.config.AgentProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Mutable budget for one ask request. Never shared between requests. */
@RequiredArgsConstructor
@Slf4j
public final class AgentRunBudget {

    private final AgentProperties limits;
    private final long startedAt = System.nanoTime();
    private int modelCalls;
    private int toolCalls;

    public void checkTime() {
        if (System.nanoTime() - startedAt >= limits.maxDuration().toNanos()) {
            log.warn("Agent time limit reached: model calls={}, tool calls={}", modelCalls, toolCalls);
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Agent time limit reached");
        }
    }

    public void beforeModelCall() {
        checkTime();
        if (modelCalls >= limits.maxModelCalls()) {
            log.warn("Agent model call limit reached: used={}, limit={}", modelCalls, limits.maxModelCalls());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Agent model call limit reached");
        }
        modelCalls++;
    }

    public void checkToolBatch(int count) {
        checkTime();
        if (modelCalls >= limits.maxModelCalls()) {
            log.warn("Agent cannot execute tools: no model calls left for their results (used={}, limit={})",
                    modelCalls, limits.maxModelCalls());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Agent model call limit reached");
        }
        if (count > limits.maxToolCalls() - toolCalls) {
            log.warn("Agent tool call limit reached: used={}, requested={}, limit={}",
                    toolCalls, count, limits.maxToolCalls());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Agent tool call limit reached");
        }
    }

    public void beforeToolCall() {
        checkToolBatch(1);
        toolCalls++;
    }
}
