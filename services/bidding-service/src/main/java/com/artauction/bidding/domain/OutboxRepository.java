package com.artauction.bidding.domain;

import java.util.List;

/** Domain port for transactional outbox persistence. */
public interface OutboxRepository {

    OutboxEvent save(OutboxEvent event);

    /**
     * Claims up to {@code batchSize} unpublished outbox rows using
     * {@code SELECT ... FOR UPDATE SKIP LOCKED}, making concurrent multi-replica relays safe.
     */
    List<OutboxEvent> claimUnpublishedBatch(int batchSize);

    long countUnpublished();
}
