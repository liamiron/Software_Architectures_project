package com.artauction.bidding.application;

import java.time.Clock;
import java.util.List;

import com.artauction.bidding.domain.EventPublisher;
import com.artauction.bidding.domain.OutboxEvent;
import com.artauction.bidding.domain.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stateless transactional-outbox relay. Claims unpublished events with
 * {@code FOR UPDATE SKIP LOCKED} so multiple replicas can run safely in parallel.
 * Marks an event published ONLY after the broker confirms durable receipt.
 */
@Service
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outboxRepository;
    private final EventPublisher eventPublisher;
    private final Clock clock;
    private final int batchSize;

    public OutboxRelay(
            OutboxRepository outboxRepository,
            EventPublisher eventPublisher,
            Clock clock,
            @Value("${bidding.outbox.batch-size:50}") int batchSize) {
        this.outboxRepository = outboxRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    /** Relays up to one batch of unpublished outbox events. Returns the number successfully published. */
    @Transactional
    public int relayBatch() {
        List<OutboxEvent> pending = outboxRepository.claimUnpublishedBatch(batchSize);
        int publishedCount = 0;
        for (OutboxEvent event : pending) {
            try {
                eventPublisher.publishConfirmed(event);
                outboxRepository.save(event.markPublished(clock.instant()));
                publishedCount++;
            } catch (RuntimeException ex) {
                log.warn("Failed to publish outbox event {} ({}), will retry: {}",
                        event.id(), event.routingKey(), ex.getMessage());
                outboxRepository.save(event.markFailed(ex.getMessage()));
            }
        }
        return publishedCount;
    }
}
