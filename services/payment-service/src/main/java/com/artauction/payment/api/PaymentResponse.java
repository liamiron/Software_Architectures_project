package com.artauction.payment.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.payment.domain.Payment;
import com.artauction.payment.domain.PaymentStatus;

public record PaymentResponse(
        UUID paymentId,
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

    static PaymentResponse from(Payment p) {
        return new PaymentResponse(
                p.getId(),
                p.getAuctionId(),
                p.getWinnerId(),
                p.getAmount(),
                p.getReservePrice(),
                p.isReserveMet(),
                p.getStatus(),
                p.getPaymentMethod(),
                p.getProviderReference(),
                p.getFailureReason(),
                p.getCreatedAtUtc(),
                p.getUpdatedAtUtc());
    }
}
