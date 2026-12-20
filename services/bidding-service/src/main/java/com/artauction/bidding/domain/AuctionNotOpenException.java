package com.artauction.bidding.domain;

public final class AuctionNotOpenException extends BiddingException {
    public AuctionNotOpenException(String code, String message) {
        super(code, message);
    }
}
