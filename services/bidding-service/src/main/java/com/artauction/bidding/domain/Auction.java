package com.artauction.bidding.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure domain aggregate representing an active or closed auction inside bidding-service.
 *
 * <p>All time validations use a server-provided UTC {@link Instant} (AGENTS.md guardrail 3).
 * No framework annotations or persistence details live here.
 */
public final class Auction {

    public static final Duration DEFAULT_ANTI_SNIPE_WINDOW = Duration.ofSeconds(5);

    private final UUID id;
    private final String artistId;
    private final BigDecimal startingPrice;
    private final BigDecimal reservePrice;
    private BigDecimal currentPrice;
    private String highestBidderId;
    private int bidCount;
    private AuctionStatus status;
    private final Instant startTimeUtc;
    private Instant endTimeUtc;
    private boolean endingSoonNotified;
    private Instant closedAtUtc;

    public Auction(
            UUID id,
            String artistId,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            BigDecimal currentPrice,
            String highestBidderId,
            int bidCount,
            AuctionStatus status,
            Instant startTimeUtc,
            Instant endTimeUtc) {
        this(id, artistId, startingPrice, reservePrice, currentPrice, highestBidderId, bidCount,
                status, startTimeUtc, endTimeUtc, false, null);
    }

    public Auction(
            UUID id,
            String artistId,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            BigDecimal currentPrice,
            String highestBidderId,
            int bidCount,
            AuctionStatus status,
            Instant startTimeUtc,
            Instant endTimeUtc,
            boolean endingSoonNotified,
            Instant closedAtUtc) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.artistId = requireNonBlank(artistId, "artistId");
        this.startingPrice = validatePositivePrice(startingPrice, "startingPrice");
        this.reservePrice = validateNonNegativePrice(reservePrice, "reservePrice");
        this.currentPrice = validatePositivePrice(currentPrice, "currentPrice");
        this.highestBidderId = highestBidderId;
        if (bidCount < 0) {
            throw new IllegalArgumentException("bidCount must not be negative");
        }
        this.bidCount = bidCount;
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.startTimeUtc = Objects.requireNonNull(startTimeUtc, "startTimeUtc must not be null");
        this.endTimeUtc = Objects.requireNonNull(endTimeUtc, "endTimeUtc must not be null");
        if (!endTimeUtc.isAfter(startTimeUtc)) {
            throw new InvalidBidException("endTimeUtc must be strictly after startTimeUtc");
        }
        this.endingSoonNotified = endingSoonNotified;
        this.closedAtUtc = closedAtUtc;
    }

    /** Factory for creating a newly opened auction at its starting price. */
    public static Auction openNew(
            UUID id,
            String artistId,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            Instant startTimeUtc,
            Instant endTimeUtc) {
        BigDecimal normalizedStart = normalizeMoney(validatePositivePrice(startingPrice, "startingPrice"));
        BigDecimal normalizedReserve = normalizeMoney(validateNonNegativePrice(reservePrice, "reservePrice"));
        return new Auction(
                id,
                artistId,
                normalizedStart,
                normalizedReserve,
                normalizedStart,
                null,
                0,
                AuctionStatus.OPEN,
                startTimeUtc,
                endTimeUtc,
                false,
                null);
    }

    /**
     * Validates and applies a new bid using the server-side UTC timestamp and the default
     * 3-second anti-sniping soft-close rule.
     */
    public BidPlacedResult placeBid(UUID bidId, String bidderId, BigDecimal amount, Instant serverNowUtc) {
        return placeBid(bidId, bidderId, amount, serverNowUtc, DEFAULT_ANTI_SNIPE_WINDOW);
    }

    /**
     * Validates and applies a new bid using the server-side UTC timestamp.
     * If a valid bid is accepted with fewer than {@code antiSnipeWindow} seconds remaining,
     * {@code endTimeUtc} is atomically extended to {@code serverNowUtc + antiSnipeWindow}.
     * Must be invoked inside an ACID transaction holding a row lock on this auction.
     */
    public BidPlacedResult placeBid(
            UUID bidId, String bidderId, BigDecimal amount, Instant serverNowUtc, Duration antiSnipeWindow) {
        Objects.requireNonNull(bidId, "bidId must not be null");
        Objects.requireNonNull(serverNowUtc, "serverNowUtc must not be null");

        if (bidderId == null || bidderId.isBlank()) {
            throw new InvalidBidException("bidderId must not be blank");
        }
        if (artistId.equals(bidderId)) {
            throw new InvalidBidException("Artist cannot bid on their own auction");
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidBidException("Bid amount must be positive");
        }
        if (amount.scale() > 2) {
            throw new InvalidBidException("Bid amount cannot have more than 2 decimal places");
        }
        if (status != AuctionStatus.OPEN) {
            throw new AuctionNotOpenException("AUCTION_CLOSED", "Auction " + id + " is closed");
        }
        if (serverNowUtc.isBefore(startTimeUtc)) {
            throw new AuctionNotOpenException("AUCTION_NOT_STARTED", "Auction " + id + " has not started yet");
        }
        if (!serverNowUtc.isBefore(endTimeUtc)) {
            throw new AuctionNotOpenException("AUCTION_EXPIRED", "Auction " + id + " bidding window has expired");
        }

        BigDecimal normalizedAmount = normalizeMoney(amount);
        if (normalizedAmount.compareTo(currentPrice) <= 0) {
            throw new BidTooLowException(normalizedAmount, currentPrice);
        }

        String previousBidder = this.highestBidderId;
        this.bidCount += 1;
        this.currentPrice = normalizedAmount;
        this.highestBidderId = bidderId;

        boolean extended = false;
        if (antiSnipeWindow != null && antiSnipeWindow.isPositive()) {
            Instant minimumEndUtc = serverNowUtc.plus(antiSnipeWindow);
            if (this.endTimeUtc.isBefore(minimumEndUtc)) {
                this.endTimeUtc = minimumEndUtc;
                extended = true;
            }
        }

        Bid bid = new Bid(bidId, id, bidderId, normalizedAmount, this.bidCount, serverNowUtc);
        return new BidPlacedResult(bid, previousBidder, this.endTimeUtc, extended);
    }

    /** Marks that {@code auction.ending_soon} has been enqueued for this auction. */
    public void markEndingSoonNotified() {
        this.endingSoonNotified = true;
    }

    /**
     * Atomically transitions an expired OPEN auction to CLOSED using server-side UTC time.
     * Returns {@code true} if the state transitioned, or {@code false} if already closed.
     */
    public boolean close(Instant serverNowUtc) {
        Objects.requireNonNull(serverNowUtc, "serverNowUtc must not be null");
        if (this.status == AuctionStatus.CLOSED) {
            return false;
        }
        if (serverNowUtc.isBefore(endTimeUtc)) {
            throw new IllegalStateException("Cannot close auction " + id + " before endTimeUtc");
        }
        this.status = AuctionStatus.CLOSED;
        this.closedAtUtc = serverNowUtc;
        return true;
    }

    /** True only when at least one bid was placed and the final price meets or exceeds the reserve. */
    public boolean isReserveMet() {
        return highestBidderId != null && currentPrice.compareTo(reservePrice) >= 0;
    }

    public UUID getId() {
        return id;
    }

    public String getArtistId() {
        return artistId;
    }

    public BigDecimal getStartingPrice() {
        return startingPrice;
    }

    public BigDecimal getReservePrice() {
        return reservePrice;
    }

    public BigDecimal getCurrentPrice() {
        return currentPrice;
    }

    public String getHighestBidderId() {
        return highestBidderId;
    }

    public int getBidCount() {
        return bidCount;
    }

    public AuctionStatus getStatus() {
        return status;
    }

    public Instant getStartTimeUtc() {
        return startTimeUtc;
    }

    public Instant getEndTimeUtc() {
        return endTimeUtc;
    }

    public boolean isEndingSoonNotified() {
        return endingSoonNotified;
    }

    public Instant getClosedAtUtc() {
        return closedAtUtc;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidBidException(field + " must not be blank");
        }
        return value;
    }

    private static BigDecimal validatePositivePrice(BigDecimal value, String field) {
        if (value == null || value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidBidException(field + " must be positive");
        }
        if (value.scale() > 2) {
            throw new InvalidBidException(field + " cannot have more than 2 decimal places");
        }
        return value;
    }

    private static BigDecimal validateNonNegativePrice(BigDecimal value, String field) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            throw new InvalidBidException(field + " must not be negative");
        }
        if (value.scale() > 2) {
            throw new InvalidBidException(field + " cannot have more than 2 decimal places");
        }
        return value;
    }

    private static BigDecimal normalizeMoney(BigDecimal value) {
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }
}
