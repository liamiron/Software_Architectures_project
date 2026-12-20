package com.artauction.payment.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import com.artauction.payment.domain.PaymentAuditEntry;
import com.artauction.payment.domain.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "payment_audit_log")
class PaymentAuditJpaEntity {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "auction_id", nullable = false)
    private UUID auctionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 24)
    private PaymentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 24)
    private PaymentStatus toStatus;

    @Column(name = "actor", nullable = false, length = 64)
    private String actor;

    @Column(name = "detail", nullable = false, columnDefinition = "TEXT")
    private String detail;

    @Column(name = "recorded_at_utc", nullable = false)
    private Instant recordedAtUtc;

    protected PaymentAuditJpaEntity() {
    }

    static PaymentAuditJpaEntity fromDomain(PaymentAuditEntry entry) {
        PaymentAuditJpaEntity e = new PaymentAuditJpaEntity();
        e.id = entry.id();
        e.paymentId = entry.paymentId();
        e.auctionId = entry.auctionId();
        e.fromStatus = entry.fromStatus();
        e.toStatus = entry.toStatus();
        e.actor = entry.actor();
        e.detail = entry.detail();
        e.recordedAtUtc = entry.recordedAtUtc();
        return e;
    }

    PaymentAuditEntry toDomain() {
        return new PaymentAuditEntry(id, paymentId, auctionId, fromStatus, toStatus, actor, detail, recordedAtUtc);
    }
}
