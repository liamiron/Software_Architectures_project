package com.artauction.catalog.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Persisted collector profile (username-only) stored in {@code catalog_db}. */
public record CollectorProfile(
        UUID id,
        String displayName,
        Instant createdAtUtc) {

    public CollectorProfile {
        Objects.requireNonNull(id, "id must not be null");
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        displayName = displayName.trim();
        if (displayName.length() > 60) {
            throw new IllegalArgumentException("displayName must be at most 60 characters");
        }
        Objects.requireNonNull(createdAtUtc, "createdAtUtc must not be null");
    }
}
