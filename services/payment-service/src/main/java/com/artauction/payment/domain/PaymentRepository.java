package com.artauction.payment.domain;

import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository {

    Optional<Payment> findByAuctionId(UUID auctionId);

    Optional<Payment> findByAuctionIdForUpdate(UUID auctionId);

    Payment save(Payment payment);
}
