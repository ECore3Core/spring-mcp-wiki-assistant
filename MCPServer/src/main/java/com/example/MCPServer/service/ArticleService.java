package com.example.MCPServer.service;

import com.example.MCPServer.dto.wiki.Article;
import com.example.MCPServer.dto.wiki.ArticleSummary;
import com.example.MCPServer.config.WikiArticleProperties;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ArticleService {

    private final Path articleDirectory;
    private final ConcurrentHashMap<String, Article> articles = new ConcurrentHashMap<>();

    public ArticleService(WikiArticleProperties properties) throws IOException {
        this.articleDirectory = properties.directory().toAbsolutePath().normalize();
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:wiki/*.md");
        for (Resource resource : resources) {
            String filename = resource.getFilename();
            if (filename == null || !filename.matches("[a-z0-9]+(?:-[a-z0-9]+)*\\.md")) {
                throw new IOException("Invalid article filename: " + filename);
            }
            try (InputStream input = resource.getInputStream()) {
                addLoadedArticle(filename.substring(0, filename.length() - 3),
                        new String(input.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        if (Files.exists(articleDirectory)) {
            try (var files = Files.list(articleDirectory)) {
                for (Path file : files.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().endsWith(".md"))
                        .sorted().toList()) {
                    String filename = file.getFileName().toString();
                    String id = filename.substring(0, filename.length() - 3);
                    if (!id.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) {
                        throw new IOException("Invalid article filename: " + filename);
                    }
                    addLoadedArticle(id, Files.readString(file, StandardCharsets.UTF_8));
                }
            }
        }
    }

    private void addLoadedArticle(String id, String text) throws IOException {
        String normalized = text.replace("\r\n", "\n");
        int newline = normalized.indexOf('\n');
        if (!normalized.startsWith("# ") || newline < 3 || normalized.substring(newline).isBlank()) {
            throw new IOException("Invalid article: " + id);
        }
        Article article = new Article(id, normalized.substring(2, newline).strip(),
                normalized.substring(newline).strip());
        if (articles.putIfAbsent(id, article) != null) {
            throw new IOException("Duplicate article ID: " + id);
        }
    }

    public List<ArticleSummary> listArticles() {
        return articles.values().stream()
                .map(a -> new ArticleSummary(a.id(), a.title()))
                .sorted(Comparator.comparing(ArticleSummary::id))
                .toList();
    }

    public Optional<Article> getArticle(String id) {
        return Optional.ofNullable(articles.get(id));
    }

    public List<ArticleSummary> searchArticles(String query) {
        String term = query.strip().toLowerCase(Locale.ROOT);
        if (term.isEmpty()) return List.of();
        return articles.values().stream()
                .filter(a -> a.title().toLowerCase(Locale.ROOT).contains(term)
                        || a.content().toLowerCase(Locale.ROOT).contains(term))
                .map(a -> new ArticleSummary(a.id(), a.title()))
                .sorted(Comparator.comparing(ArticleSummary::id))
                .toList();
    }

    public synchronized Article addArticle(String id, String title, String content) {
        if (id == null || !id.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) {
            throw new IllegalArgumentException("ID must contain lowercase latin letters, digits and hyphens");
        }
        if (title == null || title.isBlank() || title.contains("\n") || title.contains("\r")) {
            throw new IllegalArgumentException("Title must be a non-empty single line");
        }
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("Content must not be empty");
        }
        if (articles.containsKey(id)) {
            throw new IllegalArgumentException("Article ID already exists: " + id);
        }

        try {
            Files.createDirectories(articleDirectory);
            Path file = articleDirectory.resolve(id + ".md").normalize();
            if (!file.getParent().equals(articleDirectory)) {
                throw new IllegalArgumentException("Invalid article ID");
            }
            Files.writeString(file, "# " + title.strip() + "\n\n" + content.strip() + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            Article article = new Article(id, title.strip(), content.strip());
            articles.put(id, article);
            return article;
        } catch (FileAlreadyExistsException ex) {
            throw new IllegalArgumentException("Article ID already exists: " + id, ex);
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not save article", ex);
        }
    }
}
