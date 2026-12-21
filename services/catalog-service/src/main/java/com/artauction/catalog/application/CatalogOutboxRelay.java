package com.artauction.catalog.application;

import java.time.Clock;
import java.util.List;

import com.artauction.catalog.domain.CatalogEventPublisher;
import com.artauction.catalog.domain.CatalogOutboxRepository;
import com.artauction.catalog.domain.OutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Multi-replica-safe transactional outbox relay for {@code catalog-service}.
 * Claims pending {@code auction.created} rows with {@code FOR UPDATE SKIP LOCKED},
 * publishes with RabbitMQ confirms, and marks them {@code PUBLISHED}.
 */
@Service
public class CatalogOutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(CatalogOutboxRelay.class);

    private final CatalogOutboxRepository outboxRepository;
    private final CatalogEventPublisher eventPublisher;
    private final Clock clock;
    private final int batchSize;

    public CatalogOutboxRelay(
            CatalogOutboxRepository outboxRepository,
            CatalogEventPublisher eventPublisher,
            Clock clock,
            @Value("${catalog.outbox.batch-size:50}") int batchSize) {
        this.outboxRepository = outboxRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    @Transactional
    public int publishPendingBatch() {
        List<OutboxEvent> pending = outboxRepository.claimPendingBatch(batchSize);
        int published = 0;
        for (OutboxEvent event : pending) {
            try {
                eventPublisher.publishConfirmed(event);
                outboxRepository.save(event.markPublished(clock.instant()));
                published++;
            } catch (RuntimeException ex) {
                log.warn("Failed to relay catalog outbox event {} ({}): {}",
                        event.id(), event.routingKey(), ex.getMessage());
                break;
            }
        }
        return published;
    }
}
