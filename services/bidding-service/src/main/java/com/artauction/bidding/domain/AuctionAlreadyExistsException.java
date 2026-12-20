package com.artauction.bidding.domain;

import java.util.UUID;

public final class AuctionAlreadyExistsException extends BiddingException {
    public AuctionAlreadyExistsException(UUID auctionId) {
        super("AUCTION_ALREADY_EXISTS", "Auction already exists: " + auctionId);
    }
}
