package com.example.MCPHost.service;

import com.example.MCPHost.dto.mcp.ToolResult;
import com.example.MCPHost.dto.wiki.ArticleDocument;
import com.example.MCPHost.dto.wiki.ArticleCreateRequest;
import com.example.MCPHost.dto.mcp.ToolDescription;
import com.example.MCPHost.harness.McpCallExecutor;
import com.example.MCPHost.observability.McpTraceContext;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class WikiMcpService {

    private final McpSyncClient client;
    private final ObjectMapper json;
    private final McpCallExecutor calls;
    private final McpTraceContext traceContext;

    public List<ToolDescription> listTools() {
        return calls.execute("list_tools", true, () -> client.listTools(null, traceContext.metadata())).tools().stream()
                .map(tool -> new ToolDescription(tool.name(), tool.description(), tool.inputSchema()))
                .toList();
    }

    public ToolResult listArticles() {
        return callTool("list_articles", Map.of());
    }

    public ToolResult getArticle(String id) {
        return callTool("get_article", Map.of("id", id));
    }

    public ArticleDocument getArticleDocument(String id) {
        if (!id.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid article ID");
        }
        ToolResult result = getArticle(id);
        if (result.error()) {
            boolean missing = result.content().stream().anyMatch(text -> text.contains("Article not found:"));
            throw new ResponseStatusException(missing ? HttpStatus.NOT_FOUND : HttpStatus.BAD_GATEWAY,
                    missing ? "Article not found" : "Wiki tool failed");
        }
        try {
            return json.readValue(result.content().getFirst(), ArticleDocument.class);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid article response", ex);
        }
    }

    public ToolResult searchArticles(String query) {
        return callTool("search_articles", Map.of("query", query));
    }

    public ToolResult addArticle(ArticleCreateRequest article) {
        return callTool("add_article", Map.of(
                "id", article.id(),
                "title", article.title(),
                "content", article.content()
        ));
    }

    public ToolResult invoke(String name, Map<String, Object> arguments) {
        return switch (name) {
            case "list_articles" -> {
                if (!arguments.isEmpty()) throw new IllegalArgumentException("Expected no arguments");
                yield listArticles();
            }
            case "get_article" -> getArticle(requiredString(arguments, "id"));
            case "search_articles" -> searchArticles(requiredString(arguments, "query"));
            case "add_article" -> {
                if (!arguments.keySet().equals(java.util.Set.of("id", "title", "content"))
                        || arguments.values().stream().anyMatch(value -> !(value instanceof String string)
                        || string.isBlank())) {
                    throw new IllegalArgumentException("Expected non-empty id, title and content");
                }
                yield addArticle(new ArticleCreateRequest(
                        (String) arguments.get("id"),
                        (String) arguments.get("title"),
                        (String) arguments.get("content")));
            }
            default -> throw new IllegalArgumentException("Unknown tool");
        };
    }

    private String requiredString(Map<String, Object> arguments, String key) {
        if (arguments.size() != 1 || !(arguments.get(key) instanceof String value) || value.isBlank()) {
            throw new IllegalArgumentException("Expected a non-empty string: " + key);
        }
        return value;
    }

    private ToolResult callTool(String name, Map<String, Object> arguments) {
        boolean readOnly = java.util.Set.of("list_articles", "get_article", "search_articles").contains(name);
        McpSchema.CallToolResult result = calls.execute(name, readOnly,
                () -> client.callTool(new McpSchema.CallToolRequest(name, arguments, traceContext.metadata())));
        List<String> texts = result.content().stream()
                .filter(McpSchema.TextContent.class::isInstance)
                .map(McpSchema.TextContent.class::cast)
                .map(McpSchema.TextContent::text)
                .toList();
        return new ToolResult(Boolean.TRUE.equals(result.isError()), texts);
    }
}
