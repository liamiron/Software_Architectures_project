package com.artauction.bidding.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Result of accepting a bid. Carries {@code previousBidderId} (for {@code bid.outbid}),
 * the effective {@code endTimeUtc}, and whether the 3-second anti-sniping rule extended the clock.
 */
public record BidPlacedResult(Bid bid, String previousBidderId, Instant endTimeUtc, boolean extended) {

    public BidPlacedResult {
        Objects.requireNonNull(bid, "bid must not be null");
        Objects.requireNonNull(endTimeUtc, "endTimeUtc must not be null");
    }

    public boolean outbidAnotherUser() {
        return previousBidderId != null && !previousBidderId.equals(bid.bidderId());
    }
}
