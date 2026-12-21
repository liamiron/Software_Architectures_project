package com.artauction.catalog.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import com.artauction.catalog.domain.CollectorProfile;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "collector_profiles")
class CollectorProfileJpaEntity {

    @Id
    private UUID id;

    @Column(name = "display_name", nullable = false, unique = true, length = 80)
    private String displayName;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    protected CollectorProfileJpaEntity() {}

    static CollectorProfileJpaEntity fromDomain(CollectorProfile p) {
        CollectorProfileJpaEntity e = new CollectorProfileJpaEntity();
        e.id = p.id();
        e.displayName = p.displayName();
        e.createdAtUtc = p.createdAtUtc();
        return e;
    }

    CollectorProfile toDomain() {
        return new CollectorProfile(id, displayName, createdAtUtc);
    }
}
