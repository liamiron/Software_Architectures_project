package com.artauction.catalog.domain;

import java.util.List;

public interface CatalogOutboxRepository {
    OutboxEvent save(OutboxEvent event);
    List<OutboxEvent> claimPendingBatch(int limit);
}
