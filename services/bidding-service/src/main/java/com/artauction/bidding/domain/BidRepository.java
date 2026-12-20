package com.artauction.bidding.domain;

import java.util.List;
import java.util.UUID;

/** Domain port for accepted bid persistence. */
public interface BidRepository {

    Bid save(Bid bid);

    List<Bid> findByAuctionIdOrderBySequenceNumberAsc(UUID auctionId);
}
