package com.example.MCPHost.exception;

import lombok.Getter;

@Getter
public class AgentLimitExceededException extends RuntimeException {

    private final AgentLimitType limitType;

    public AgentLimitExceededException(AgentLimitType limitType) {
        super(switch (limitType) {
            case MODEL_CALLS -> "Agent model call limit reached";
            case TOOL_CALLS -> "Agent tool call limit reached";
            case DURATION -> "Agent time limit reached";
        });
        this.limitType = limitType;
    }
}
