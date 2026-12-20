package com.artauction.bidding.domain;

/** Base type for domain-rule violations in bidding-service. */
public abstract class BiddingException extends RuntimeException {

    private final String code;

    protected BiddingException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
