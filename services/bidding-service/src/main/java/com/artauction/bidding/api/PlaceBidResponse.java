package com.artauction.bidding.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.domain.BidPlacedResult;

public record PlaceBidResponse(
        UUID bidId,
        UUID auctionId,
        String bidderId,
        BigDecimal amount,
        long sequenceNumber,
        Instant serverTimestampUtc,
        String previousBidderId,
        Instant endTimeUtc,
        boolean extended) {

    static PlaceBidResponse from(BidPlacedResult result) {
        return new PlaceBidResponse(
                result.bid().id(),
                result.bid().auctionId(),
                result.bid().bidderId(),
                result.bid().amount(),
                result.bid().sequenceNumber(),
                result.bid().serverTimestampUtc(),
                result.previousBidderId(),
                result.endTimeUtc(),
                result.extended());
    }
}
