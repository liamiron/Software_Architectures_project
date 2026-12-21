package com.artauction.catalog.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Catalog listing projection synchronized asynchronously with {@code bidding-service} via RabbitMQ. */
public class CatalogAuction {

    private final UUID id;
    private final UUID artworkId;
    private final String lotNumber;
    private final String artistId;
    private final BigDecimal startingPrice;
    private final BigDecimal reservePrice;
    private BigDecimal currentPrice;
    private String highestBidderId;
    private int bidCount;
    private CatalogAuctionStatus status;
    private final Instant startTimeUtc;
    private Instant endTimeUtc;
    private final Instant createdAtUtc;

    public CatalogAuction(
            UUID id,
            UUID artworkId,
            String lotNumber,
            String artistId,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            BigDecimal currentPrice,
            String highestBidderId,
            int bidCount,
            CatalogAuctionStatus status,
            Instant startTimeUtc,
            Instant endTimeUtc,
            Instant createdAtUtc) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.artworkId = Objects.requireNonNull(artworkId, "artworkId must not be null");
        this.lotNumber = requireNonBlank(lotNumber, "lotNumber");
        this.artistId = requireNonBlank(artistId, "artistId");
        this.startingPrice = normalizePositive(startingPrice, "startingPrice");
        this.reservePrice = normalizeNonNegative(reservePrice, "reservePrice");
        this.currentPrice = normalizeNonNegative(currentPrice, "currentPrice");
        this.highestBidderId = highestBidderId;
        this.bidCount = Math.max(0, bidCount);
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.startTimeUtc = Objects.requireNonNull(startTimeUtc, "startTimeUtc must not be null");
        this.endTimeUtc = Objects.requireNonNull(endTimeUtc, "endTimeUtc must not be null");
        if (!this.endTimeUtc.isAfter(this.startTimeUtc)) {
            throw new IllegalArgumentException("endTimeUtc must be after startTimeUtc");
        }
        this.createdAtUtc = Objects.requireNonNull(createdAtUtc, "createdAtUtc must not be null");
    }

    public static CatalogAuction openNew(
            UUID id,
            UUID artworkId,
            String lotNumber,
            String artistId,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            Instant startTimeUtc,
            Instant endTimeUtc,
            Instant nowUtc) {
        return new CatalogAuction(
                id, artworkId, lotNumber, artistId,
                startingPrice, reservePrice, startingPrice,
                null, 0, CatalogAuctionStatus.OPEN,
                startTimeUtc, endTimeUtc, nowUtc);
    }

    /** Applies an asynchronous {@code bid.placed} event monotonically (including 3s soft-close extensions). */
    public boolean applyBidPlaced(String bidderId, BigDecimal amount, Instant updatedEndTimeUtc) {
        BigDecimal normalized = normalizePositive(amount, "amount");
        if (this.status == CatalogAuctionStatus.CLOSED) {
            return false;
        }
        boolean changed = false;
        if (this.bidCount == 0 || normalized.compareTo(this.currentPrice) > 0) {
            this.currentPrice = normalized;
            this.highestBidderId = bidderId;
            this.bidCount += 1;
            changed = true;
        }
        if (updatedEndTimeUtc != null && updatedEndTimeUtc.isAfter(this.endTimeUtc)) {
            this.endTimeUtc = updatedEndTimeUtc;
            changed = true;
        }
        return changed;
    }

    /** Applies an asynchronous {@code auction.closed} event idempotently. */
    public boolean applyClosed(String winnerId, BigDecimal finalPrice) {
        if (this.status == CatalogAuctionStatus.CLOSED) {
            return false;
        }
        this.status = CatalogAuctionStatus.CLOSED;
        if (finalPrice != null) {
            this.currentPrice = normalizeNonNegative(finalPrice, "finalPrice");
        }
        if (winnerId != null && !winnerId.isBlank()) {
            this.highestBidderId = winnerId;
        }
        return true;
    }

    public UUID getId() { return id; }
    public UUID getArtworkId() { return artworkId; }
    public String getLotNumber() { return lotNumber; }
    public String getArtistId() { return artistId; }
    public BigDecimal getStartingPrice() { return startingPrice; }
    public BigDecimal getReservePrice() { return reservePrice; }
    public BigDecimal getCurrentPrice() { return currentPrice; }
    public String getHighestBidderId() { return highestBidderId; }
    public int getBidCount() { return bidCount; }
    public CatalogAuctionStatus getStatus() { return status; }
    public Instant getStartTimeUtc() { return startTimeUtc; }
    public Instant getEndTimeUtc() { return endTimeUtc; }
    public Instant getCreatedAtUtc() { return createdAtUtc; }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    private static BigDecimal normalizePositive(BigDecimal val, String field) {
        if (val == null || val.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(field + " must be > 0");
        }
        return val.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal normalizeNonNegative(BigDecimal val, String field) {
        if (val == null || val.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(field + " must be >= 0");
        }
        return val.setScale(2, RoundingMode.HALF_UP);
    }
}
