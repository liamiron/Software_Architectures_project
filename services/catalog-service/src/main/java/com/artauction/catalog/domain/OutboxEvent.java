package com.artauction.catalog.domain;

import java.time.Instant;
import java.util.UUID;

public record OutboxEvent(
        UUID id,
        UUID aggregateId,
        String routingKey,
        String payload,
        String status,
        Instant createdAtUtc,
        Instant publishedAtUtc) {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PUBLISHED = "PUBLISHED";

    public static OutboxEvent pending(UUID aggregateId, String routingKey, String payload, Instant nowUtc) {
        return new OutboxEvent(UUID.randomUUID(), aggregateId, routingKey, payload, STATUS_PENDING, nowUtc, null);
    }

    public OutboxEvent markPublished(Instant nowUtc) {
        return new OutboxEvent(id, aggregateId, routingKey, payload, STATUS_PUBLISHED, createdAtUtc, nowUtc);
    }
}
