package com.example.MCPHost.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "wiki.mcp-resilience")
@Validated
public record McpResilienceProperties(@Min(1) @Max(3) int readAttempts) {
}
