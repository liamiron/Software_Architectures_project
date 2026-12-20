package com.artauction.bidding.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.domain.Bid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "bids")
class BidJpaEntity {

    @Id
    private UUID id;

    @Column(name = "auction_id", nullable = false)
    private UUID auctionId;

    @Column(name = "bidder_id", nullable = false, length = 64)
    private String bidderId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "sequence_number", nullable = false)
    private long sequenceNumber;

    @Column(name = "server_timestamp_utc", nullable = false)
    private Instant serverTimestampUtc;

    protected BidJpaEntity() {
    }

    static BidJpaEntity fromDomain(Bid bid) {
        BidJpaEntity entity = new BidJpaEntity();
        entity.id = bid.id();
        entity.auctionId = bid.auctionId();
        entity.bidderId = bid.bidderId();
        entity.amount = bid.amount();
        entity.sequenceNumber = bid.sequenceNumber();
        entity.serverTimestampUtc = bid.serverTimestampUtc();
        return entity;
    }

    Bid toDomain() {
        return new Bid(id, auctionId, bidderId, amount, sequenceNumber, serverTimestampUtc);
    }
}
