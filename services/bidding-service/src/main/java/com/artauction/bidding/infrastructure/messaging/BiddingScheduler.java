package com.artauction.bidding.infrastructure.messaging;

import com.artauction.bidding.application.AuctionClosingService;
import com.artauction.bidding.application.OutboxRelay;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled triggers for the outbox relay and ShedLock-protected auction closing jobs.
 */
@Component
class BiddingScheduler {

    private final OutboxRelay outboxRelay;
    private final AuctionClosingService auctionClosingService;

    BiddingScheduler(OutboxRelay outboxRelay, AuctionClosingService auctionClosingService) {
        this.outboxRelay = outboxRelay;
        this.auctionClosingService = auctionClosingService;
    }

    @Scheduled(fixedDelayString = "${bidding.outbox.poll-interval-ms:250}")
    void pollOutbox() {
        outboxRelay.relayBatch();
    }

    @Scheduled(fixedDelayString = "${bidding.closing.poll-interval-ms:1000}")
    @SchedulerLock(name = "bidding_ending_soon", lockAtMostFor = "PT25S", lockAtLeastFor = "PT1S")
    void checkEndingSoon() {
        auctionClosingService.processEndingSoon();
    }

    @Scheduled(fixedDelayString = "${bidding.closing.poll-interval-ms:1000}")
    @SchedulerLock(name = "bidding_close_expired", lockAtMostFor = "PT25S", lockAtLeastFor = "PT1S")
    void closeExpired() {
        auctionClosingService.closeExpiredAuctions();
    }
}
