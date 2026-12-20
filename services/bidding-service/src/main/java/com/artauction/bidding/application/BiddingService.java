package com.artauction.bidding.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionNotFoundException;
import com.artauction.bidding.domain.AuctionRepository;
import com.artauction.bidding.domain.Bid;
import com.artauction.bidding.domain.BidPlacedResult;
import com.artauction.bidding.domain.BidRepository;
import com.artauction.bidding.domain.BiddingEvents;
import com.artauction.bidding.domain.EventSerializer;
import com.artauction.bidding.domain.OutboxEvent;
import com.artauction.bidding.domain.OutboxRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Core bidding use cases. 100% stateless: all state, concurrency serialization, and
 * transactional outbox entries live in PostgreSQL.
 */
@Service
public class BiddingService {

    private final AuctionRepository auctionRepository;
    private final BidRepository bidRepository;
    private final OutboxRepository outboxRepository;
    private final EventSerializer eventSerializer;
    private final Clock clock;

    public BiddingService(
            AuctionRepository auctionRepository,
            BidRepository bidRepository,
            OutboxRepository outboxRepository,
            EventSerializer eventSerializer,
            Clock clock) {
        this.auctionRepository = auctionRepository;
        this.bidRepository = bidRepository;
        this.outboxRepository = outboxRepository;
        this.eventSerializer = eventSerializer;
        this.clock = clock;
    }

    /**
     * Places a bid inside a single ACID transaction:
     * <ol>
     *   <li>Acquires an exclusive row lock on the target auction ({@code SELECT ... FOR UPDATE}).</li>
     *   <li>Captures server-side UTC time after acquiring the lock so chronological order matches commit order.</li>
     *   <li>Persists the updated auction, immutable bid, and transactional outbox events atomically.</li>
     * </ol>
     */
    @Transactional
    public BidPlacedResult placeBid(UUID auctionId, String bidderId, BigDecimal amount) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new AuctionNotFoundException(auctionId));

        Instant serverNowUtc = clock.instant();
        BidPlacedResult result = auction.placeBid(UUID.randomUUID(), bidderId, amount, serverNowUtc);

        auctionRepository.save(auction);
        bidRepository.save(result.bid());

        enqueueBidEvents(result, serverNowUtc);
        return result;
    }

    private void enqueueBidEvents(BidPlacedResult result, Instant serverNowUtc) {
        Bid bid = result.bid();
        var placedEvent = new BiddingEvents.BidPlacedEvent(
                bid.id(), bid.auctionId(), bid.bidderId(), bid.amount(), bid.serverTimestampUtc());
        outboxRepository.save(OutboxEvent.pending(
                bid.auctionId(), BiddingEvents.BID_PLACED, eventSerializer.toJson(placedEvent), serverNowUtc));

        if (result.outbidAnotherUser()) {
            var outbidEvent = new BiddingEvents.UserOutbidEvent(
                    bid.auctionId(), result.previousBidderId(), bid.amount(), bid.serverTimestampUtc());
            outboxRepository.save(OutboxEvent.pending(
                    bid.auctionId(), BiddingEvents.BID_OUTBID, eventSerializer.toJson(outbidEvent), serverNowUtc));
        }
    }

    @Transactional(readOnly = true)
    public Auction getAuction(UUID auctionId) {
        return auctionRepository.findById(auctionId)
                .orElseThrow(() -> new AuctionNotFoundException(auctionId));
    }

    @Transactional(readOnly = true)
    public List<Bid> getBidHistory(UUID auctionId) {
        if (!auctionRepository.existsById(auctionId)) {
            throw new AuctionNotFoundException(auctionId);
        }
        return bidRepository.findByAuctionIdOrderBySequenceNumberAsc(auctionId);
    }

    public Instant currentServerTimeUtc() {
        return clock.instant();
    }
}
