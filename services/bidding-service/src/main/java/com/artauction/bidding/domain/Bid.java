package com.artauction.bidding.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable accepted bid, ordered strictly per auction by {@code sequenceNumber}. */
public record Bid(
        UUID id,
        UUID auctionId,
        String bidderId,
        BigDecimal amount,
        long sequenceNumber,
        Instant serverTimestampUtc) {

    public Bid {
        Objects.requireNonNull(id, "bid id must not be null");
        Objects.requireNonNull(auctionId, "auctionId must not be null");
        Objects.requireNonNull(bidderId, "bidderId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(serverTimestampUtc, "serverTimestampUtc must not be null");
        if (sequenceNumber <= 0) {
            throw new IllegalArgumentException("sequenceNumber must be positive");
        }
    }
}
