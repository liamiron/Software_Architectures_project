package com.artauction.bidding.domain;

import java.math.BigDecimal;

public final class BidTooLowException extends BiddingException {
    public BidTooLowException(BigDecimal attempted, BigDecimal currentPrice) {
        super("BID_TOO_LOW", "Bid amount " + attempted + " must be greater than current price " + currentPrice);
    }
}
