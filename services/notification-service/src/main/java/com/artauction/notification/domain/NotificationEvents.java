package com.artauction.notification.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Incoming RabbitMQ event contracts consumed by {@code notification-service}. */
public final class NotificationEvents {

    public static final String BID_OUTBID = "bid.outbid";
    public static final String AUCTION_ENDING_SOON = "auction.ending_soon";
    public static final String AUCTION_CLOSED = "auction.closed";

    private NotificationEvents() {
    }

    public record UserOutbidPayload(
            UUID auctionId,
            String previousBidderId,
            BigDecimal newAmount,
            Instant serverTimestampUtc) {
    }

    public record AuctionEndingSoonPayload(
            UUID auctionId,
            Instant endTimeUtc,
            BigDecimal currentPrice) {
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
