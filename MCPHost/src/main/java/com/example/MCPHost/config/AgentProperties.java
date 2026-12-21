package com.example.MCPHost.config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "wiki.agent")
@Validated
public record AgentProperties(
        @Positive int maxModelCalls,
        @Positive int maxToolCalls,
        @NotNull
        @DurationMin(inclusive = false)
        @DurationMax(days = 1)
        Duration maxDuration
) {
}
