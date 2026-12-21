package com.artauction.catalog.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Asynchronous RabbitMQ event contracts produced and consumed by {@code catalog-service}. */
public final class CatalogEvents {

    public static final String AUCTION_CREATED = "auction.created";
    public static final String BID_PLACED = "bid.placed";
    public static final String AUCTION_CLOSED = "auction.closed";

    private CatalogEvents() {
    }

    public record AuctionCreatedEvent(
            UUID auctionId,
            String artistId,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            Instant startTimeUtc,
            Instant endTimeUtc) {
    }

    public record BidPlacedPayload(
            UUID bidId,
            UUID auctionId,
            String bidderId,
            BigDecimal amount,
            Instant serverTimestampUtc,
            Instant endTimeUtc) {
    }

    public record AuctionClosedPayload(
            UUID auctionId,
            String winnerId,
            BigDecimal finalPrice,
            BigDecimal reservePrice,
            boolean reserveMet,
            Instant closedAtUtc) {
    }
}
