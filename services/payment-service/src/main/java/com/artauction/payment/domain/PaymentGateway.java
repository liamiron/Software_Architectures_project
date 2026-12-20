package com.artauction.payment.domain;

import java.math.BigDecimal;
import java.util.UUID;

/** Port for the local mock payment provider (zero external SaaS dependencies). */
public interface PaymentGateway {

    ChargeResult charge(UUID auctionId, String buyerId, BigDecimal amount, String paymentMethod);
}
