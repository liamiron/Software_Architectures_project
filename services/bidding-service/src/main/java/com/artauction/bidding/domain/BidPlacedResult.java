package com.artauction.bidding.domain;

import java.util.Objects;

/**
 * Result of accepting a bid. Carries {@code previousBidderId} so Milestone 3 can emit
 * {@code bid.outbid} without changing the domain contract.
 */
public record BidPlacedResult(Bid bid, String previousBidderId) {

    public BidPlacedResult {
        Objects.requireNonNull(bid, "bid must not be null");
    }

    public boolean outbidAnotherUser() {
        return previousBidderId != null && !previousBidderId.equals(bid.bidderId());
    }
}
