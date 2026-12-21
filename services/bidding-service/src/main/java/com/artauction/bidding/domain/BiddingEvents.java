package com.artauction.bidding.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Asynchronous event contracts published by bidding-service to {@code auction.events}
 * (see docs/ARCHITECTURE_SPEC.md §6).
 */
public final class BiddingEvents {

    public static final String BID_PLACED = "bid.placed";
    public static final String BID_OUTBID = "bid.outbid";
    public static final String AUCTION_ENDING_SOON = "auction.ending_soon";
    public static final String AUCTION_CLOSED = "auction.closed";

    private BiddingEvents() {
    }

    public record BidPlacedEvent(
            UUID bidId,
            UUID auctionId,
            String bidderId,
            BigDecimal amount,
            Instant serverTimestampUtc,
            Instant endTimeUtc) {
    }

    public record UserOutbidEvent(
            UUID auctionId,
            String previousBidderId,
            BigDecimal newAmount,
            Instant serverTimestampUtc) {
    }

    public record AuctionEndingSoonEvent(
            UUID auctionId,
            Instant endTimeUtc,
            BigDecimal currentPrice) {
    }

    public record AuctionClosedEvent(
            UUID auctionId,
            String winnerId,
            BigDecimal finalPrice,
            BigDecimal reservePrice,
            boolean reserveMet,
            Instant closedAtUtc) {
    }
}
