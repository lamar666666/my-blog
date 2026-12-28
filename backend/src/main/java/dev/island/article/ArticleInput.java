package dev.island.article;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;

public record ArticleInput(
    @NotBlank @Size(max = 180) String title,
    @NotBlank @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") @Size(max = 160) String slug,
    @NotBlank @Size(max = 500) String excerpt,
    @NotBlank @Size(max = 200000) String content,
    @NotBlank @Size(max = 40) String category,
    @Size(max = 240) String tags,
    @Size(max = 1024) String cover,
    boolean published,
    boolean featured,
    LocalDateTime scheduledPublishAt
) {}
