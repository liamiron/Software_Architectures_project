package com.artauction.catalog.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WatchlistRepository {
    void add(String userId, UUID auctionId, Instant nowUtc);
    void remove(String userId, UUID auctionId);
    List<UUID> findActiveAuctionIdsByUser(String userId, Instant serverNowUtc);
}
