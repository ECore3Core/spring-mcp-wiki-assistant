package com.example.MCPServer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

@ConfigurationProperties(prefix = "wiki.articles")
public record WikiArticleProperties(Path directory) {
}
