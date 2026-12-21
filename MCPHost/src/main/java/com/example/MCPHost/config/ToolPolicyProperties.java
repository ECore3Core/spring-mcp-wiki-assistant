package com.example.MCPHost.config;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.Set;

@ConfigurationProperties(prefix = "wiki.tool-policy")
@Validated
public record ToolPolicyProperties(@NotNull Set<String> allowedTools) {
}
