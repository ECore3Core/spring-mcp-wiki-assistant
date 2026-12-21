package com.example.MCPServer.tools;

import com.example.MCPServer.dto.wiki.Article;
import com.example.MCPServer.dto.wiki.ArticleSummary;
import com.example.MCPServer.service.ArticleService;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ArticleTools {

    private final ArticleService articles;

    public ArticleTools(ArticleService articles) {
        this.articles = articles;
    }

    @McpTool(name = "list_articles", description = "List wiki article IDs and titles")
    public List<ArticleSummary> listArticles() {
        return articles.listArticles();
    }

    @McpTool(name = "get_article", description = "Get a full wiki article by ID")
    public Article getArticle(
            @McpToolParam(description = "Article ID, for example spring-boot", required = true) String id) {
        return articles.getArticle(id)
                .orElseThrow(() -> new IllegalArgumentException("Article not found: " + id));
    }

    @McpTool(name = "search_articles", description = "Search wiki article titles and contents by substring")
    public List<ArticleSummary> searchArticles(
            @McpToolParam(description = "Search text", required = true) String query) {
        return articles.searchArticles(query);
    }

    @McpTool(name = "add_article", description = "Add a new wiki article with a unique ID, title and Markdown content")
    public Article addArticle(
            @McpToolParam(description = "Unique lowercase ID using hyphens, for example spring-ai-basics",
                    required = true) String id,
            @McpToolParam(description = "One-line article title", required = true) String title,
            @McpToolParam(description = "Article body in Markdown", required = true) String content) {
        return articles.addArticle(id, title, content);
    }
}
