package com.artauction.payment.domain;

public record ChargeResult(boolean approved, String providerReference, String failureReason) {

    public static ChargeResult success(String providerReference) {
        return new ChargeResult(true, providerReference, null);
    }

    public static ChargeResult declined(String failureReason) {
        return new ChargeResult(false, null, failureReason);
    }
}
