package com.example.MCPHost.harness;

import com.example.MCPHost.config.AgentProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Mutable budget for one ask request. Never shared between requests. */
@RequiredArgsConstructor
public final class AgentRunBudget {

    private final AgentProperties limits;
    private final long startedAt = System.nanoTime();
    private int modelCalls;
    private int toolCalls;

    public void checkTime() {
        if (System.nanoTime() - startedAt >= limits.maxDuration().toNanos()) {
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Agent time limit reached");
        }
    }

    public void beforeModelCall() {
        checkTime();
        if (modelCalls >= limits.maxModelCalls()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Agent model call limit reached");
        }
        modelCalls++;
    }

    public void checkToolBatch(int count) {
        checkTime();
        if (modelCalls >= limits.maxModelCalls()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Agent model call limit reached");
        }
        if (count > limits.maxToolCalls() - toolCalls) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Agent tool call limit reached");
        }
    }

    public void beforeToolCall() {
        checkToolBatch(1);
        toolCalls++;
    }
}
