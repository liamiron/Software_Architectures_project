package com.artauction.bidding.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Domain port for auction persistence. */
public interface AuctionRepository {

    Optional<Auction> findById(UUID auctionId);

    /**
     * Loads the auction while acquiring an exclusive row-level database lock
     * ({@code SELECT ... FOR UPDATE}) for the duration of the surrounding transaction.
     */
    Optional<Auction> findByIdForUpdate(UUID auctionId);

    /**
     * Locks and returns OPEN auctions approaching their deadline that have not yet emitted
     * {@code auction.ending_soon} ({@code FOR UPDATE SKIP LOCKED}).
     */
    List<Auction> findEndingSoonForUpdateSkipLocked(java.time.Instant nowUtc, java.time.Instant thresholdUtc, int limit);

    /**
     * Locks and returns OPEN auctions whose {@code endTimeUtc <= nowUtc}
     * ({@code FOR UPDATE SKIP LOCKED}) so concurrent bid transactions never deadlock with closing.
     */
    List<Auction> findExpiredOpenForUpdateSkipLocked(java.time.Instant nowUtc, int limit);

    boolean existsById(UUID auctionId);

    Auction save(Auction auction);
}
