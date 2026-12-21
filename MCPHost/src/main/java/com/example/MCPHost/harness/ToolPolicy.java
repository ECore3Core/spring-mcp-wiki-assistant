package com.example.MCPHost.harness;

import com.example.MCPHost.config.ToolPolicyProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class ToolPolicy {

    private final ToolPolicyProperties properties;

    public boolean isAllowed(String name) {
        return properties.allowedTools().contains(name);
    }

    public void checkAllowed(String name) {
        if (!isAllowed(name)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tool is disabled by host policy");
        }
    }

    public boolean requiresConfirmation(String name) {
        return "add_article".equals(name);
    }
}
