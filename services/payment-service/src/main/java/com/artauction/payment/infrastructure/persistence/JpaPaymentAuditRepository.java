package com.artauction.payment.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import com.artauction.payment.domain.PaymentAuditEntry;
import com.artauction.payment.domain.PaymentAuditRepository;
import org.springframework.stereotype.Repository;

@Repository
class JpaPaymentAuditRepository implements PaymentAuditRepository {

    private final SpringDataPaymentAuditRepository delegate;

    JpaPaymentAuditRepository(SpringDataPaymentAuditRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public PaymentAuditEntry append(PaymentAuditEntry entry) {
        return delegate.saveAndFlush(PaymentAuditJpaEntity.fromDomain(entry)).toDomain();
    }

    @Override
    public List<PaymentAuditEntry> findByAuctionIdOrderByRecordedAtUtcAsc(UUID auctionId) {
        return delegate.findByAuctionIdOrderByRecordedAtUtcAsc(auctionId)
                .stream()
                .map(PaymentAuditJpaEntity::toDomain)
                .toList();
    }
}
