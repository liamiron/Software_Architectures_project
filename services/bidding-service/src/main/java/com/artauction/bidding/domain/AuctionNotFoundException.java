package com.artauction.bidding.domain;

import java.util.UUID;

public final class AuctionNotFoundException extends BiddingException {
    public AuctionNotFoundException(UUID auctionId) {
        super("AUCTION_NOT_FOUND", "Auction not found: " + auctionId);
    }
}
