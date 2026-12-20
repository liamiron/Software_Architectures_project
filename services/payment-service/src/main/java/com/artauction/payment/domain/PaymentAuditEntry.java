package com.artauction.payment.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable append-only audit entry recording every payment state transition. */
public record PaymentAuditEntry(
        UUID id,
        UUID paymentId,
        UUID auctionId,
        PaymentStatus fromStatus,
        PaymentStatus toStatus,
        String actor,
        String detail,
        Instant recordedAtUtc) {

    public PaymentAuditEntry {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(paymentId, "paymentId must not be null");
        Objects.requireNonNull(auctionId, "auctionId must not be null");
        Objects.requireNonNull(toStatus, "toStatus must not be null");
        Objects.requireNonNull(actor, "actor must not be null");
        Objects.requireNonNull(detail, "detail must not be null");
        Objects.requireNonNull(recordedAtUtc, "recordedAtUtc must not be null");
    }

    public static PaymentAuditEntry create(
            Payment payment,
            PaymentStatus fromStatus,
            PaymentStatus toStatus,
            String actor,
            String detail,
            Instant recordedAtUtc) {
        return new PaymentAuditEntry(
                UUID.randomUUID(),
                payment.getId(),
                payment.getAuctionId(),
                fromStatus,
                toStatus,
                actor,
                detail,
                recordedAtUtc);
    }
}
