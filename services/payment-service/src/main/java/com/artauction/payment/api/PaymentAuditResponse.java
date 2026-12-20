package com.artauction.payment.api;

import java.time.Instant;
import java.util.UUID;

import com.artauction.payment.domain.PaymentAuditEntry;
import com.artauction.payment.domain.PaymentStatus;

public record PaymentAuditResponse(
        UUID auditId,
        UUID paymentId,
        UUID auctionId,
        PaymentStatus fromStatus,
        PaymentStatus toStatus,
        String actor,
        String detail,
        Instant recordedAtUtc) {

    static PaymentAuditResponse from(PaymentAuditEntry e) {
        return new PaymentAuditResponse(
                e.id(),
                e.paymentId(),
                e.auctionId(),
                e.fromStatus(),
                e.toStatus(),
                e.actor(),
                e.detail(),
                e.recordedAtUtc());
    }
}
