package com.artauction.bidding.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionNotFoundException;
import com.artauction.bidding.domain.AuctionRealtimeUpdate;
import com.artauction.bidding.domain.AuctionRepository;
import com.artauction.bidding.domain.Bid;
import com.artauction.bidding.domain.BidPlacedResult;
import com.artauction.bidding.domain.BidRepository;
import com.artauction.bidding.domain.BiddingEvents;
import com.artauction.bidding.domain.EventSerializer;
import com.artauction.bidding.domain.OutboxEvent;
import com.artauction.bidding.domain.OutboxRepository;
import com.artauction.bidding.domain.RealTimeBroadcaster;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Core bidding use cases. 100% stateless: all state, concurrency serialization, and
 * transactional outbox entries live in PostgreSQL; real-time fan-out uses Redis Pub/Sub.
 */
@Service
public class BiddingService {

    private final AuctionRepository auctionRepository;
    private final BidRepository bidRepository;
    private final OutboxRepository outboxRepository;
    private final EventSerializer eventSerializer;
    private final RealTimeBroadcaster realTimeBroadcaster;
    private final Clock clock;
    private final Duration antiSnipeWindow;

    public BiddingService(
            AuctionRepository auctionRepository,
            BidRepository bidRepository,
            OutboxRepository outboxRepository,
            EventSerializer eventSerializer,
            RealTimeBroadcaster realTimeBroadcaster,
            Clock clock,
            @Value("${bidding.anti-sniping.min-remaining-seconds:5}") long antiSnipeSeconds) {
        this.auctionRepository = auctionRepository;
        this.bidRepository = bidRepository;
        this.outboxRepository = outboxRepository;
        this.eventSerializer = eventSerializer;
        this.realTimeBroadcaster = realTimeBroadcaster;
        this.clock = clock;
        this.antiSnipeWindow = Duration.ofSeconds(Math.max(0, antiSnipeSeconds));
    }

    /**
     * Places a bid inside a single ACID transaction:
     * <ol>
     *   <li>Acquires an exclusive row lock on the target auction ({@code SELECT ... FOR UPDATE}).</li>
     *   <li>Captures server-side UTC time after acquiring the lock so chronological order matches commit order.</li>
     *   <li>Persists the updated auction, immutable bid, and transactional outbox events atomically.</li>
     *   <li>Registers an {@code afterCommit} hook to broadcast the update over Redis Pub/Sub.</li>
     * </ol>
     */
    @Transactional
    public BidPlacedResult placeBid(UUID auctionId, String bidderId, BigDecimal amount) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new AuctionNotFoundException(auctionId));

        Instant serverNowUtc = clock.instant();
        BidPlacedResult result = auction.placeBid(UUID.randomUUID(), bidderId, amount, serverNowUtc, antiSnipeWindow);

        auctionRepository.save(auction);
        bidRepository.save(result.bid());

        enqueueBidEvents(result, serverNowUtc);

        AuctionRealtimeUpdate update = AuctionRealtimeUpdate.bidPlaced(auction, result.bid());
        broadcastAfterCommit(update);
        return result;
    }

    private void enqueueBidEvents(BidPlacedResult result, Instant serverNowUtc) {
        Bid bid = result.bid();
        var placedEvent = new BiddingEvents.BidPlacedEvent(
                bid.id(), bid.auctionId(), bid.bidderId(), bid.amount(), bid.serverTimestampUtc(), result.endTimeUtc());
        outboxRepository.save(OutboxEvent.pending(
                bid.auctionId(), BiddingEvents.BID_PLACED, eventSerializer.toJson(placedEvent), serverNowUtc));

        if (result.outbidAnotherUser()) {
            var outbidEvent = new BiddingEvents.UserOutbidEvent(
                    bid.auctionId(), result.previousBidderId(), bid.amount(), bid.serverTimestampUtc());
            outboxRepository.save(OutboxEvent.pending(
                    bid.auctionId(), BiddingEvents.BID_OUTBID, eventSerializer.toJson(outbidEvent), serverNowUtc));
        }
    }

    private void broadcastAfterCommit(AuctionRealtimeUpdate update) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                realTimeBroadcaster.broadcast(update);
            }
        });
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
