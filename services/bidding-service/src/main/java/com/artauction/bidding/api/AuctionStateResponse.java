package com.artauction.bidding.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionStatus;

public record AuctionStateResponse(
        UUID auctionId,
        String artistId,
        BigDecimal startingPrice,
        BigDecimal reservePrice,
        BigDecimal currentPrice,
        String highestBidderId,
        int bidCount,
        AuctionStatus status,
        Instant startTimeUtc,
        Instant endTimeUtc,
        Instant serverTimeUtc) {

    static AuctionStateResponse from(Auction auction, Instant serverTimeUtc) {
        return new AuctionStateResponse(
                auction.getId(),
                auction.getArtistId(),
                auction.getStartingPrice(),
                auction.getReservePrice(),
                auction.getCurrentPrice(),
                auction.getHighestBidderId(),
                auction.getBidCount(),
                auction.getStatus(),
                auction.getStartTimeUtc(),
                auction.getEndTimeUtc(),
                serverTimeUtc);
    }
}
