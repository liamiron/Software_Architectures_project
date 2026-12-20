package com.artauction.bidding.domain;

public final class InvalidBidException extends BiddingException {
    public InvalidBidException(String message) {
        super("INVALID_BID", message);
    }
}
