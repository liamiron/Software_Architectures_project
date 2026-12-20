package com.artauction.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Contract of {@code auction.closed} consumed from RabbitMQ (docs/ARCHITECTURE_SPEC.md §6). */
public record AuctionClosedPayload(
        UUID auctionId,
        String winnerId,
        BigDecimal finalPrice,
        BigDecimal reservePrice,
        boolean reserveMet,
        Instant closedAtUtc) {
}
