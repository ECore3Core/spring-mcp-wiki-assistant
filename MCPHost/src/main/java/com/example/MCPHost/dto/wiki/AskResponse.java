package com.example.MCPHost.dto.wiki;

public record AskResponse(String question, String answer, ArticleCreateRequest proposedArticle, String proposalId) {
}
