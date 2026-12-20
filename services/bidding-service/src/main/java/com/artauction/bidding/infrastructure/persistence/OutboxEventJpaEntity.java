package com.artauction.bidding.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.domain.OutboxEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "outbox_events")
class OutboxEventJpaEntity {

    @Id
    private UUID id;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "routing_key", nullable = false, length = 64)
    private String routingKey;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    @Column(name = "published_at_utc")
    private Instant publishedAtUtc;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    protected OutboxEventJpaEntity() {
    }

    static OutboxEventJpaEntity fromDomain(OutboxEvent event) {
        OutboxEventJpaEntity entity = new OutboxEventJpaEntity();
        entity.id = event.id();
        entity.aggregateId = event.aggregateId();
        entity.routingKey = event.routingKey();
        entity.payload = event.payload();
        entity.createdAtUtc = event.createdAtUtc();
        entity.publishedAtUtc = event.publishedAtUtc();
        entity.attempts = event.attempts();
        entity.lastError = event.lastError();
        return entity;
    }

    OutboxEvent toDomain() {
        return new OutboxEvent(id, aggregateId, routingKey, payload, createdAtUtc, publishedAtUtc, attempts, lastError);
    }
}
