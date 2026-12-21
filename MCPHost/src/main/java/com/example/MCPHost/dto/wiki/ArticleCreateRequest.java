package com.example.MCPHost.dto.wiki;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ArticleCreateRequest(
        @NotBlank @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") String id,
        @NotBlank @Pattern(regexp = "[^\\r\\n]+") String title,
        @NotBlank String content
) {
}
