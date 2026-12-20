package com.artauction.bidding.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Real-time payload pushed to all live viewers of an auction over Redis Pub/Sub -> WebSocket.
 * {@code type} is one of {@code AUCTION_SNAPSHOT}, {@code BID_PLACED}, or {@code AUCTION_CLOSED}.
 */
public record AuctionRealtimeUpdate(
        String type,
        UUID auctionId,
        BigDecimal currentPrice,
        String highestBidderId,
        int bidCount,
        AuctionStatus status,
        Long sequenceNumber,
        Instant endTimeUtc,
        Instant serverTimestampUtc) {

    public static final String TYPE_SNAPSHOT = "AUCTION_SNAPSHOT";
    public static final String TYPE_BID_PLACED = "BID_PLACED";
    public static final String TYPE_AUCTION_CLOSED = "AUCTION_CLOSED";

    public static AuctionRealtimeUpdate snapshot(Auction auction, Instant serverNowUtc) {
        return new AuctionRealtimeUpdate(
                TYPE_SNAPSHOT,
                auction.getId(),
                auction.getCurrentPrice(),
                auction.getHighestBidderId(),
                auction.getBidCount(),
                auction.getStatus(),
                null,
                auction.getEndTimeUtc(),
                serverNowUtc);
    }

    public static AuctionRealtimeUpdate bidPlaced(Auction auction, Bid bid) {
        return new AuctionRealtimeUpdate(
                TYPE_BID_PLACED,
                auction.getId(),
                auction.getCurrentPrice(),
                auction.getHighestBidderId(),
                auction.getBidCount(),
                auction.getStatus(),
                bid.sequenceNumber(),
                auction.getEndTimeUtc(),
                bid.serverTimestampUtc());
    }

    public static AuctionRealtimeUpdate auctionClosed(Auction auction) {
        return new AuctionRealtimeUpdate(
                TYPE_AUCTION_CLOSED,
                auction.getId(),
                auction.getCurrentPrice(),
                auction.getHighestBidderId(),
                auction.getBidCount(),
                auction.getStatus(),
                null,
                auction.getEndTimeUtc(),
                auction.getClosedAtUtc());
    }
}
