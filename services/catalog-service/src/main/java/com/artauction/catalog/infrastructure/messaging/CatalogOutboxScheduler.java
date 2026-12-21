package com.artauction.catalog.infrastructure.messaging;

import com.artauction.catalog.application.CatalogOutboxRelay;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class CatalogOutboxScheduler {

    private final CatalogOutboxRelay outboxRelay;

    CatalogOutboxScheduler(CatalogOutboxRelay outboxRelay) {
        this.outboxRelay = outboxRelay;
    }

    @Scheduled(fixedDelayString = "${catalog.outbox.poll-interval-ms:250}")
    void relayPending() {
        outboxRelay.publishPendingBatch();
    }
}
