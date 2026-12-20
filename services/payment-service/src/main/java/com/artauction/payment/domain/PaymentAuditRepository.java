package com.artauction.payment.domain;

import java.util.List;
import java.util.UUID;

/** Append-only audit log port (no update or delete operations exist by design). */
public interface PaymentAuditRepository {

    PaymentAuditEntry append(PaymentAuditEntry entry);

    List<PaymentAuditEntry> findByAuctionIdOrderByRecordedAtUtcAsc(UUID auctionId);
}
