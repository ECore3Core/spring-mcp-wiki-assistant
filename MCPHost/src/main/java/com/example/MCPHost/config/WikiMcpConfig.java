package com.example.MCPHost.config;

import io.modelcontextprotocol.client.McpSyncClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class WikiMcpConfig {

    @Bean(destroyMethod = "")
    public McpSyncClient wikiMcpClient(@Qualifier("mcpSyncClients") List<McpSyncClient> clients) {
        return clients.getFirst();
    }
}
