package com.artauction.bidding.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.domain.Bid;

public record BidResponse(
        UUID bidId,
        UUID auctionId,
        String bidderId,
        BigDecimal amount,
        long sequenceNumber,
        Instant serverTimestampUtc) {

    static BidResponse from(Bid bid) {
        return new BidResponse(
                bid.id(),
                bid.auctionId(),
                bid.bidderId(),
                bid.amount(),
                bid.sequenceNumber(),
                bid.serverTimestampUtc());
    }
}
