package com.artauction.catalog.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.catalog.domain.CatalogAuction;
import com.artauction.catalog.domain.CatalogAuctionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "catalog_auctions")
class CatalogAuctionJpaEntity {

    @Id
    private UUID id;

    @Column(name = "artwork_id", nullable = false)
    private UUID artworkId;

    @Column(name = "lot_number", nullable = false, length = 40)
    private String lotNumber;

    @Column(name = "artist_id", nullable = false, length = 120)
    private String artistId;

    @Column(name = "starting_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal startingPrice;

    @Column(name = "reserve_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal reservePrice;

    @Column(name = "current_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal currentPrice;

    @Column(name = "highest_bidder_id", length = 120)
    private String highestBidderId;

    @Column(name = "bid_count", nullable = false)
    private int bidCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CatalogAuctionStatus status;

    @Column(name = "start_time_utc", nullable = false)
    private Instant startTimeUtc;

    @Column(name = "end_time_utc", nullable = false)
    private Instant endTimeUtc;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    protected CatalogAuctionJpaEntity() {}

    static CatalogAuctionJpaEntity fromDomain(CatalogAuction a) {
        CatalogAuctionJpaEntity e = new CatalogAuctionJpaEntity();
        e.id = a.getId();
        e.artworkId = a.getArtworkId();
        e.lotNumber = a.getLotNumber();
        e.artistId = a.getArtistId();
        e.startingPrice = a.getStartingPrice();
        e.reservePrice = a.getReservePrice();
        e.currentPrice = a.getCurrentPrice();
        e.highestBidderId = a.getHighestBidderId();
        e.bidCount = a.getBidCount();
        e.status = a.getStatus();
        e.startTimeUtc = a.getStartTimeUtc();
        e.endTimeUtc = a.getEndTimeUtc();
        e.createdAtUtc = a.getCreatedAtUtc();
        return e;
    }

    CatalogAuction toDomain() {
        return new CatalogAuction(
                id, artworkId, lotNumber, artistId,
                startingPrice, reservePrice, currentPrice,
                highestBidderId, bidCount, status,
                startTimeUtc, endTimeUtc, createdAtUtc);
    }
}
