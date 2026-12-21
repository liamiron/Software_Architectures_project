package com.artauction.catalog.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import com.artauction.catalog.domain.OutboxEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "outbox_events")
class CatalogOutboxJpaEntity {

    @Id
    private UUID id;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "routing_key", nullable = false, length = 80)
    private String routingKey;

    @Column(name = "payload", nullable = false)
    private String payload;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    @Column(name = "published_at_utc")
    private Instant publishedAtUtc;

    protected CatalogOutboxJpaEntity() {}

    static CatalogOutboxJpaEntity fromDomain(OutboxEvent e) {
        CatalogOutboxJpaEntity entity = new CatalogOutboxJpaEntity();
        entity.id = e.id();
        entity.aggregateId = e.aggregateId();
        entity.routingKey = e.routingKey();
        entity.payload = e.payload();
        entity.status = e.status();
        entity.createdAtUtc = e.createdAtUtc();
        entity.publishedAtUtc = e.publishedAtUtc();
        return entity;
    }

    OutboxEvent toDomain() {
        return new OutboxEvent(id, aggregateId, routingKey, payload, status, createdAtUtc, publishedAtUtc);
    }
}
