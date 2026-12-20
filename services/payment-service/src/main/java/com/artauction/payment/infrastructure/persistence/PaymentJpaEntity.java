package com.artauction.payment.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.payment.domain.Payment;
import com.artauction.payment.domain.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "payments")
class PaymentJpaEntity {

    @Id
    private UUID id;

    @Column(name = "auction_id", nullable = false, unique = true)
    private UUID auctionId;

    @Column(name = "winner_id", length = 64)
    private String winnerId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "reserve_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal reservePrice;

    @Column(name = "reserve_met", nullable = false)
    private boolean reserveMet;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private PaymentStatus status;

    @Column(name = "payment_method", length = 64)
    private String paymentMethod;

    @Column(name = "provider_reference", length = 128)
    private String providerReference;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    @Column(name = "updated_at_utc", nullable = false)
    private Instant updatedAtUtc;

    protected PaymentJpaEntity() {
    }

    static PaymentJpaEntity fromDomain(Payment payment) {
        PaymentJpaEntity e = new PaymentJpaEntity();
        e.id = payment.getId();
        e.auctionId = payment.getAuctionId();
        e.winnerId = payment.getWinnerId();
        e.amount = payment.getAmount();
        e.reservePrice = payment.getReservePrice();
        e.reserveMet = payment.isReserveMet();
        e.status = payment.getStatus();
        e.paymentMethod = payment.getPaymentMethod();
        e.providerReference = payment.getProviderReference();
        e.failureReason = payment.getFailureReason();
        e.createdAtUtc = payment.getCreatedAtUtc();
        e.updatedAtUtc = payment.getUpdatedAtUtc();
        return e;
    }

    Payment toDomain() {
        return new Payment(
                id,
                auctionId,
                winnerId,
                amount,
                reservePrice,
                reserveMet,
                status,
                paymentMethod,
                providerReference,
                failureReason,
                createdAtUtc,
                updatedAtUtc);
    }
}
