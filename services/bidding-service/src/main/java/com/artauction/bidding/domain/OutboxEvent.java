package com.artauction.bidding.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Outbox entry persisted in the same ACID transaction as the domain mutation
 * to guarantee 0% data loss even if the service crashes before RabbitMQ publishing.
 */
public record OutboxEvent(
        UUID id,
        UUID aggregateId,
        String routingKey,
        String payload,
        Instant createdAtUtc,
        Instant publishedAtUtc,
        int attempts,
        String lastError) {

    public OutboxEvent {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        Objects.requireNonNull(routingKey, "routingKey must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        Objects.requireNonNull(createdAtUtc, "createdAtUtc must not be null");
    }

    public static OutboxEvent pending(UUID aggregateId, String routingKey, String payload, Instant createdAtUtc) {
        return new OutboxEvent(UUID.randomUUID(), aggregateId, routingKey, payload, createdAtUtc, null, 0, null);
    }

    public OutboxEvent markPublished(Instant publishedAtUtc) {
        return new OutboxEvent(id, aggregateId, routingKey, payload, createdAtUtc, publishedAtUtc, attempts + 1, null);
    }

    public OutboxEvent markFailed(String errorMessage) {
        return new OutboxEvent(id, aggregateId, routingKey, payload, createdAtUtc, null, attempts + 1, errorMessage);
    }
}
