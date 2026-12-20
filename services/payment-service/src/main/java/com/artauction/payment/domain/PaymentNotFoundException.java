package com.artauction.payment.domain;

import java.util.UUID;

public final class PaymentNotFoundException extends PaymentException {
    public PaymentNotFoundException(UUID auctionId) {
        super("PAYMENT_NOT_FOUND", "No payment record found for auction " + auctionId);
    }
}
