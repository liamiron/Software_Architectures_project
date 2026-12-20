package com.artauction.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure domain aggregate representing the single idempotent payment record for a closed auction.
 * Uniqueness per {@code auctionId} ensures duplicate {@code auction.closed} events or repeat
 * checkout clicks never double-charge a buyer (AGENTS.md guardrail 6).
 */
public final class Payment {

    private final UUID id;
    private final UUID auctionId;
    private final String winnerId;
    private final BigDecimal amount;
    private final BigDecimal reservePrice;
    private final boolean reserveMet;
    private PaymentStatus status;
    private String paymentMethod;
    private String providerReference;
    private String failureReason;
    private final Instant createdAtUtc;
    private Instant updatedAtUtc;

    public Payment(
            UUID id,
            UUID auctionId,
            String winnerId,
            BigDecimal amount,
            BigDecimal reservePrice,
            boolean reserveMet,
            PaymentStatus status,
            String paymentMethod,
            String providerReference,
            String failureReason,
            Instant createdAtUtc,
            Instant updatedAtUtc) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.auctionId = Objects.requireNonNull(auctionId, "auctionId must not be null");
        this.winnerId = winnerId;
        this.amount = Objects.requireNonNull(amount, "amount must not be null");
        this.reservePrice = Objects.requireNonNull(reservePrice, "reservePrice must not be null");
        this.reserveMet = reserveMet;
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.paymentMethod = paymentMethod;
        this.providerReference = providerReference;
        this.failureReason = failureReason;
        this.createdAtUtc = Objects.requireNonNull(createdAtUtc, "createdAtUtc must not be null");
        this.updatedAtUtc = Objects.requireNonNull(updatedAtUtc, "updatedAtUtc must not be null");
    }

    public static Payment fromAuctionClosed(AuctionClosedPayload event, Instant nowUtc) {
        Objects.requireNonNull(event, "event must not be null");
        Objects.requireNonNull(nowUtc, "nowUtc must not be null");
        boolean payable = event.reserveMet() && event.winnerId() != null && !event.winnerId().isBlank();
        PaymentStatus initialStatus = payable ? PaymentStatus.PENDING_CHECKOUT : PaymentStatus.NOT_REQUIRED;
        return new Payment(
                UUID.randomUUID(),
                event.auctionId(),
                event.winnerId(),
                event.finalPrice(),
                event.reservePrice(),
                event.reserveMet(),
                initialStatus,
                null,
                null,
                null,
                nowUtc,
                nowUtc);
    }

    public void assertCanAttemptCharge(String buyerId) {
        if (status == PaymentStatus.NOT_REQUIRED) {
            throw new PaymentConflictException("PAYMENT_NOT_REQUIRED", "No payment is required for auction " + auctionId);
        }
        if (winnerId != null && !winnerId.equals(buyerId)) {
            throw new PaymentConflictException("NOT_AUCTION_WINNER", "Only the winning bidder may pay for this auction");
        }
    }

    public PaymentStatus markCompleted(String method, String reference, Instant nowUtc) {
        PaymentStatus previous = this.status;
        this.status = PaymentStatus.COMPLETED;
        this.paymentMethod = method;
        this.providerReference = reference;
        this.failureReason = null;
        this.updatedAtUtc = nowUtc;
        return previous;
    }

    public PaymentStatus markFailed(String method, String reason, Instant nowUtc) {
        PaymentStatus previous = this.status;
        this.status = PaymentStatus.FAILED;
        this.paymentMethod = method;
        this.failureReason = reason;
        this.updatedAtUtc = nowUtc;
        return previous;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAuctionId() {
        return auctionId;
    }

    public String getWinnerId() {
        return winnerId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getReservePrice() {
        return reservePrice;
    }

    public boolean isReserveMet() {
        return reserveMet;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getPaymentMethod() {
        return paymentMethod;
    }

    public String getProviderReference() {
        return providerReference;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAtUtc() {
        return createdAtUtc;
    }

    public Instant getUpdatedAtUtc() {
        return updatedAtUtc;
    }
}
