package com.artauction.payment.domain;

public final class PaymentConflictException extends PaymentException {
    public PaymentConflictException(String code, String message) {
        super(code, message);
    }
}
