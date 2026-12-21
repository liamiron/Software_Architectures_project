package com.artauction.catalog.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Artwork metadata owned by {@code catalog_db}; binary image bytes live strictly in object storage. */
public record Artwork(
        UUID id,
        String artistId,
        String artistName,
        String title,
        String medium,
        String style,
        String dimensions,
        String description,
        String objectKey,
        String contentType,
        long sizeBytes,
        Instant createdAtUtc) {

    public Artwork {
        Objects.requireNonNull(id, "id must not be null");
        artistId = requireNonBlank(artistId, "artistId");
        artistName = requireNonBlank(artistName, "artistName");
        title = requireNonBlank(title, "title");
        medium = requireNonBlank(medium, "medium");
        style = (style == null || style.isBlank()) ? medium : style.trim();
        dimensions = (dimensions == null || dimensions.isBlank()) ? "24 × 36 in" : dimensions.trim();
        description = (description == null || description.isBlank())
                ? "Original " + medium.toLowerCase() + " artwork by " + artistName + "."
                : description.trim();
        objectKey = requireNonBlank(objectKey, "objectKey");
        contentType = requireNonBlank(contentType, "contentType");
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must be >= 0");
        }
        Objects.requireNonNull(createdAtUtc, "createdAtUtc must not be null");
    }

    public String imageUrl() {
        return "/api/artworks/" + id + "/image";
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
