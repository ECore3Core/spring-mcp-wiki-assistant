package com.example.MCPHost.dto.harness;

import com.example.MCPHost.dto.wiki.ArticleCreateRequest;

public record ToolExecutionResult(String content, ArticleCreateRequest proposedArticle, String outcome) {
}
