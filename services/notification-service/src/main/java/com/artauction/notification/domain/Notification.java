package com.artauction.notification.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Persisted alert record owned exclusively by {@code notification-service}.
 *
 * <p>Personal events ({@code bid.outbid}, {@code auction.closed}) target a single
 * {@code recipientId}. Broadcast events ({@code auction.ending_soon}) store a single row
 * with {@link #BROADCAST_RECIPIENT} to prevent N-user write amplification.
 */
public class Notification {

    public static final String BROADCAST_RECIPIENT = "ALL";

    private final UUID id;
    private final String sourceEventId;
    private final String recipientId;
    private final NotificationType type;
    private final UUID auctionId;
    private final String title;
    private final String message;
    private final BigDecimal amount;
    private final Instant createdAtUtc;
    private Instant readAtUtc;

    public Notification(
            UUID id,
            String sourceEventId,
            String recipientId,
            NotificationType type,
            UUID auctionId,
            String title,
            String message,
            BigDecimal amount,
            Instant createdAtUtc,
            Instant readAtUtc) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.sourceEventId = requireNonBlank(sourceEventId, "sourceEventId");
        this.recipientId = requireNonBlank(recipientId, "recipientId");
        this.type = Objects.requireNonNull(type, "type must not be null");
        this.auctionId = Objects.requireNonNull(auctionId, "auctionId must not be null");
        this.title = requireNonBlank(title, "title");
        this.message = requireNonBlank(message, "message");
        this.amount = amount == null ? null : amount.setScale(2, RoundingMode.HALF_UP);
        this.createdAtUtc = Objects.requireNonNull(createdAtUtc, "createdAtUtc must not be null");
        this.readAtUtc = readAtUtc;
    }

    public static Notification userOutbid(
            String sourceEventId,
            String previousBidderId,
            UUID auctionId,
            BigDecimal newAmount,
            Instant nowUtc) {
        String formatted = formatCurrency(newAmount);
        return new Notification(
                UUID.randomUUID(),
                sourceEventId,
                previousBidderId,
                NotificationType.USER_OUTBID,
                auctionId,
                "You were outbid",
                "Another collector bid " + formatted + ". Place a higher bid to stay in the lead.",
                newAmount,
                nowUtc,
                null);
    }

    public static Notification auctionEndingSoon(
            String sourceEventId,
            UUID auctionId,
            BigDecimal currentPrice,
            Instant nowUtc) {
        String formatted = formatCurrency(currentPrice);
        return new Notification(
                UUID.randomUUID(),
                sourceEventId,
                BROADCAST_RECIPIENT,
                NotificationType.AUCTION_ENDING_SOON,
                auctionId,
                "Auction ending soon",
                "Final moments to bid — current highest bid is " + formatted + ".",
                currentPrice,
                nowUtc,
                null);
    }

    public static Notification auctionClosedWinner(
            String sourceEventId,
            String winnerId,
            UUID auctionId,
            BigDecimal finalPrice,
            Instant nowUtc) {
        String formatted = formatCurrency(finalPrice);
        return new Notification(
                UUID.randomUUID(),
                sourceEventId,
                winnerId,
                NotificationType.AUCTION_CLOSED,
                auctionId,
                "You won the auction!",
                "Congratulations — your winning bid of " + formatted + " is confirmed. Complete checkout now.",
                finalPrice,
                nowUtc,
                null);
    }

    public static Notification auctionClosedReserveNotMet(
            String sourceEventId,
            String highestBidderId,
            UUID auctionId,
            BigDecimal finalPrice,
            Instant nowUtc) {
        String formatted = formatCurrency(finalPrice);
        return new Notification(
                UUID.randomUUID(),
                sourceEventId,
                highestBidderId,
                NotificationType.AUCTION_CLOSED,
                auctionId,
                "Auction closed — reserve not met",
                "The auction closed at " + formatted + ", below the artist's reserve price.",
                finalPrice,
                nowUtc,
                null);
    }

    public boolean isBroadcast() {
        return BROADCAST_RECIPIENT.equals(recipientId);
    }

    public boolean isRead() {
        return readAtUtc != null;
    }

    /** Marks a personal notification as read. Broadcast rows remain immutable shared records. */
    public boolean markRead(Instant nowUtc) {
        Objects.requireNonNull(nowUtc, "nowUtc must not be null");
        if (isBroadcast() || this.readAtUtc != null) {
            return false;
        }
        this.readAtUtc = nowUtc;
        return true;
    }

    public UUID getId() {
        return id;
    }

    public String getSourceEventId() {
        return sourceEventId;
    }

    public String getRecipientId() {
        return recipientId;
    }

    public NotificationType getType() {
        return type;
    }

    public UUID getAuctionId() {
        return auctionId;
    }

    public String getTitle() {
        return title;
    }

    public String getMessage() {
        return message;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Instant getCreatedAtUtc() {
        return createdAtUtc;
    }

    public Instant getReadAtUtc() {
        return readAtUtc;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    private static String formatCurrency(BigDecimal amount) {
        if (amount == null) {
            return "$0";
        }
        BigDecimal scaled = amount.setScale(2, RoundingMode.HALF_UP);
        if (scaled.stripTrailingZeros().scale() <= 0) {
            return "$" + String.format("%,d", scaled.longValue());
        }
        return "$" + String.format("%,.2f", scaled);
    }
}
