package com.artauction.catalog.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import com.artauction.catalog.domain.Artwork;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "artworks")
class ArtworkJpaEntity {

    @Id
    private UUID id;

    @Column(name = "artist_id", nullable = false, length = 120)
    private String artistId;

    @Column(name = "artist_name", nullable = false, length = 160)
    private String artistName;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "medium", nullable = false, length = 120)
    private String medium;

    @Column(name = "style", nullable = false, length = 80)
    private String style;

    @Column(name = "dimensions", nullable = false, length = 80)
    private String dimensions;

    @Column(name = "description", nullable = false)
    private String description;

    @Column(name = "object_key", nullable = false, unique = true, length = 260)
    private String objectKey;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    protected ArtworkJpaEntity() {}

    static ArtworkJpaEntity fromDomain(Artwork a) {
        ArtworkJpaEntity e = new ArtworkJpaEntity();
        e.id = a.id();
        e.artistId = a.artistId();
        e.artistName = a.artistName();
        e.title = a.title();
        e.medium = a.medium();
        e.style = a.style();
        e.dimensions = a.dimensions();
        e.description = a.description();
        e.objectKey = a.objectKey();
        e.contentType = a.contentType();
        e.sizeBytes = a.sizeBytes();
        e.createdAtUtc = a.createdAtUtc();
        return e;
    }

    Artwork toDomain() {
        return new Artwork(
                id, artistId, artistName, title, medium, style, dimensions, description,
                objectKey, contentType, sizeBytes, createdAtUtc);
    }
}
