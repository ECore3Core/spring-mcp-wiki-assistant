package com.example.MCPHost.controller;

import com.example.MCPHost.dto.mcp.ToolResult;
import com.example.MCPHost.dto.wiki.AskRequest;
import com.example.MCPHost.dto.wiki.AskResponse;
import com.example.MCPHost.dto.wiki.ArticleCreateRequest;
import com.example.MCPHost.service.WikiAgentService;
import com.example.MCPHost.dto.mcp.ToolDescription;
import com.example.MCPHost.service.WikiMcpService;
import com.example.MCPHost.harness.ToolPolicy;
import com.example.MCPHost.observability.WikiTelemetry;
import com.example.MCPHost.exception.McpUnavailableException;
import jakarta.validation.Valid;
import org.slf4j.MDC;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/wiki")
@RequiredArgsConstructor
public class WikiController {

    private final WikiMcpService wiki;
    private final WikiAgentService agent;
    private final ToolPolicy toolPolicy;
    private final WikiTelemetry telemetry;

    @PostMapping("/ask")
    public AskResponse ask(@RequestBody AskRequest request) {
        return agent.ask(request.question());
    }

    @GetMapping("/tools")
    public List<ToolDescription> listTools() {
        return wiki.listTools();
    }

    @GetMapping("/articles")
    public ToolResult listArticles() {
        return wiki.listArticles();
    }

    @GetMapping("/articles/{id}")
    public ToolResult getArticle(@PathVariable("id") String id) {
        return wiki.getArticle(id);
    }

    @PostMapping("/articles")
    public ResponseEntity<ToolResult> addArticle(@Valid @RequestBody ArticleCreateRequest request) {
        return telemetry.observe("wiki.article.create", "add_article", () -> {
            telemetry.articleAction(MDC.get("proposalId") == null ? "manual_requested" : "confirmation_received");
            try {
                ResponseEntity<ToolResult> response = createArticle(request);
                telemetry.articleAction("created");
                return response;
            } catch (McpUnavailableException ex) {
                telemetry.articleAction(ex.isWriteOutcomeUnknown() ? "outcome_unknown" : "failed");
                throw ex;
            } catch (RuntimeException ex) {
                telemetry.articleAction(ex instanceof ResponseStatusException status
                        && status.getStatusCode().is4xxClientError() ? "rejected" : "failed");
                throw ex;
            }
        }, response -> "success");
    }

    private ResponseEntity<ToolResult> createArticle(ArticleCreateRequest request) {
        toolPolicy.checkAllowed("add_article");
        ToolResult result = wiki.addArticle(request);
        if (result.error()) {
            boolean duplicate = result.content().stream()
                    .anyMatch(text -> text.contains("already exists"));
            throw new ResponseStatusException(duplicate ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST,
                    result.content().isEmpty() ? "Could not add article" : result.content().getFirst());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @GetMapping("/articles/{id}/download")
    public ResponseEntity<byte[]> downloadArticle(@PathVariable("id") String id) {
        var article = wiki.getArticleDocument(id);
        byte[] file = ("# " + article.title() + "\n\n" + article.content() + "\n")
                .getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(id + ".md").build().toString())
                .contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .body(file);
    }

    @GetMapping("/articles/search")
    public ToolResult searchArticles(@RequestParam("query") String query) {
        return wiki.searchArticles(query);
    }
}
