package com.example.MCPHost.harness;

import com.example.MCPHost.config.AgentProperties;
import com.example.MCPHost.exception.AgentLimitExceededException;
import com.example.MCPHost.exception.AgentLimitType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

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
            throw new AgentLimitExceededException(AgentLimitType.DURATION);
        }
    }

    public void beforeModelCall() {
        checkTime();
        if (modelCalls >= limits.maxModelCalls()) {
            log.warn("Agent model call limit reached: used={}, limit={}", modelCalls, limits.maxModelCalls());
            throw new AgentLimitExceededException(AgentLimitType.MODEL_CALLS);
        }
        modelCalls++;
    }

    public void checkToolBatch(int count) {
        checkTime();
        if (modelCalls >= limits.maxModelCalls()) {
            log.warn("Agent cannot execute tools: no model calls left for their results (used={}, limit={})",
                    modelCalls, limits.maxModelCalls());
            throw new AgentLimitExceededException(AgentLimitType.MODEL_CALLS);
        }
        if (count > limits.maxToolCalls() - toolCalls) {
            log.warn("Agent tool call limit reached: used={}, requested={}, limit={}",
                    toolCalls, count, limits.maxToolCalls());
            throw new AgentLimitExceededException(AgentLimitType.TOOL_CALLS);
        }
    }

    public void beforeToolCall() {
        checkToolBatch(1);
        toolCalls++;
    }
}
