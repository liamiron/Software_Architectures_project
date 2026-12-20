package com.artauction.bidding.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "auctions")
class AuctionJpaEntity {

    @Id
    private UUID id;

    @Column(name = "artist_id", nullable = false, length = 64)
    private String artistId;

    @Column(name = "starting_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal startingPrice;

    @Column(name = "reserve_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal reservePrice;

    @Column(name = "current_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal currentPrice;

    @Column(name = "highest_bidder_id", length = 64)
    private String highestBidderId;

    @Column(name = "bid_count", nullable = false)
    private int bidCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private AuctionStatus status;

    @Column(name = "start_time_utc", nullable = false)
    private Instant startTimeUtc;

    @Column(name = "end_time_utc", nullable = false)
    private Instant endTimeUtc;

    @Column(name = "ending_soon_notified", nullable = false)
    private boolean endingSoonNotified;

    @Column(name = "closed_at_utc")
    private Instant closedAtUtc;

    protected AuctionJpaEntity() {
    }

    static AuctionJpaEntity fromDomain(Auction auction) {
        AuctionJpaEntity entity = new AuctionJpaEntity();
        entity.id = auction.getId();
        entity.artistId = auction.getArtistId();
        entity.startingPrice = auction.getStartingPrice();
        entity.reservePrice = auction.getReservePrice();
        entity.currentPrice = auction.getCurrentPrice();
        entity.highestBidderId = auction.getHighestBidderId();
        entity.bidCount = auction.getBidCount();
        entity.status = auction.getStatus();
        entity.startTimeUtc = auction.getStartTimeUtc();
        entity.endTimeUtc = auction.getEndTimeUtc();
        entity.endingSoonNotified = auction.isEndingSoonNotified();
        entity.closedAtUtc = auction.getClosedAtUtc();
        return entity;
    }

    Auction toDomain() {
        return new Auction(
                id,
                artistId,
                startingPrice,
                reservePrice,
                currentPrice,
                highestBidderId,
                bidCount,
                status,
                startTimeUtc,
                endTimeUtc,
                endingSoonNotified,
                closedAtUtc);
    }
}
