package com.artauction.payment.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import com.artauction.payment.domain.Payment;
import com.artauction.payment.domain.PaymentRepository;
import org.springframework.stereotype.Repository;

@Repository
class JpaPaymentRepository implements PaymentRepository {

    private final SpringDataPaymentRepository delegate;

    JpaPaymentRepository(SpringDataPaymentRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public Optional<Payment> findByAuctionId(UUID auctionId) {
        return delegate.findByAuctionId(auctionId).map(PaymentJpaEntity::toDomain);
    }

    @Override
    public Optional<Payment> findByAuctionIdForUpdate(UUID auctionId) {
        return delegate.findByAuctionIdForUpdate(auctionId).map(PaymentJpaEntity::toDomain);
    }

    @Override
    public Payment save(Payment payment) {
        return delegate.saveAndFlush(PaymentJpaEntity.fromDomain(payment)).toDomain();
    }
}
