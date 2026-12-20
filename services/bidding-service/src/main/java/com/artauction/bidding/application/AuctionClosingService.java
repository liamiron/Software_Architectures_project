package com.artauction.bidding.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionRealtimeUpdate;
import com.artauction.bidding.domain.AuctionRepository;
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
 * Fault-tolerant, server-UTC auction lifecycle transitions:
 * emits {@code auction.ending_soon} before expiration and atomically closes expired auctions
 * with an {@code auction.closed} outbox event in the same ACID transaction, followed by an
 * after-commit Redis Pub/Sub broadcast to live viewers.
 */
@Service
public class AuctionClosingService {

    private static final int BATCH_LIMIT = 50;

    private final AuctionRepository auctionRepository;
    private final OutboxRepository outboxRepository;
    private final EventSerializer eventSerializer;
    private final RealTimeBroadcaster realTimeBroadcaster;
    private final Clock clock;
    private final Duration endingSoonWindow;

    public AuctionClosingService(
            AuctionRepository auctionRepository,
            OutboxRepository outboxRepository,
            EventSerializer eventSerializer,
            RealTimeBroadcaster realTimeBroadcaster,
            Clock clock,
            @Value("${bidding.closing.ending-soon-window-seconds:300}") long endingSoonWindowSeconds) {
        this.auctionRepository = auctionRepository;
        this.outboxRepository = outboxRepository;
        this.eventSerializer = eventSerializer;
        this.realTimeBroadcaster = realTimeBroadcaster;
        this.clock = clock;
        this.endingSoonWindow = Duration.ofSeconds(endingSoonWindowSeconds);
    }

    /** Finds OPEN auctions inside the ending-soon window and enqueues {@code auction.ending_soon} once each. */
    @Transactional
    public int processEndingSoon() {
        Instant nowUtc = clock.instant();
        Instant thresholdUtc = nowUtc.plus(endingSoonWindow);
        List<Auction> endingSoon = auctionRepository.findEndingSoonForUpdateSkipLocked(nowUtc, thresholdUtc, BATCH_LIMIT);

        for (Auction auction : endingSoon) {
            auction.markEndingSoonNotified();
            auctionRepository.save(auction);

            var event = new BiddingEvents.AuctionEndingSoonEvent(
                    auction.getId(), auction.getEndTimeUtc(), auction.getCurrentPrice());
            outboxRepository.save(OutboxEvent.pending(
                    auction.getId(), BiddingEvents.AUCTION_ENDING_SOON, eventSerializer.toJson(event), nowUtc));
        }
        return endingSoon.size();
    }

    /** Atomically closes expired OPEN auctions and enqueues {@code auction.closed} in the same transaction. */
    @Transactional
    public int closeExpiredAuctions() {
        Instant nowUtc = clock.instant();
        List<Auction> expired = auctionRepository.findExpiredOpenForUpdateSkipLocked(nowUtc, BATCH_LIMIT);

        List<AuctionRealtimeUpdate> closedUpdates = new ArrayList<>();
        for (Auction auction : expired) {
            if (auction.close(nowUtc)) {
                auctionRepository.save(auction);
                var event = new BiddingEvents.AuctionClosedEvent(
                        auction.getId(),
                        auction.getHighestBidderId(),
                        auction.getCurrentPrice(),
                        auction.getReservePrice(),
                        auction.isReserveMet(),
                        auction.getClosedAtUtc());
                outboxRepository.save(OutboxEvent.pending(
                        auction.getId(), BiddingEvents.AUCTION_CLOSED, eventSerializer.toJson(event), nowUtc));
                closedUpdates.add(AuctionRealtimeUpdate.auctionClosed(auction));
            }
        }

        if (!closedUpdates.isEmpty()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    closedUpdates.forEach(realTimeBroadcaster::broadcast);
                }
            });
        }
        return closedUpdates.size();
    }
}
