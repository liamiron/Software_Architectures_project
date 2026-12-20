package com.artauction.payment.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface SpringDataPaymentAuditRepository extends JpaRepository<PaymentAuditJpaEntity, UUID> {

    List<PaymentAuditJpaEntity> findByAuctionIdOrderByRecordedAtUtcAsc(UUID auctionId);
}
