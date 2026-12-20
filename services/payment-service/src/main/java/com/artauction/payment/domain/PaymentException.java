package com.artauction.payment.domain;

public abstract class PaymentException extends RuntimeException {

    private final String code;

    protected PaymentException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
