package com.artauction.bidding;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.artauction.bidding.application.AuctionManagementService;
import com.artauction.bidding.application.BiddingService;
import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionNotOpenException;
import com.artauction.bidding.domain.Bid;
import com.artauction.bidding.domain.BidPlacedResult;
import com.artauction.bidding.domain.BidTooLowException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Multi-threaded concurrency fitness tests against real PostgreSQL (AGENTS.md guardrail 7).
 *
 * <p>Proves that {@code SELECT ... FOR UPDATE} prevents race conditions, lost updates,
 * duplicate sequence numbers, and post-deadline bid acceptance under simultaneous load.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class BiddingConcurrencyIntegrationTest {

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        InfrastructureContainers.register(registry);
    }

    @Autowired
    private AuctionManagementService auctionManagementService;

    @Autowired
    private BiddingService biddingService;

    @Test
    void simultaneousIdenticalBidsAcceptExactlyOneAndRejectTheRest() throws Exception {
        int threads = 20;
        UUID auctionId = UUID.randomUUID();
        auctionManagementService.registerAuction(
                auctionId,
                "artist-race",
                new BigDecimal("100.00"),
                new BigDecimal("100.00"),
                Instant.now().minusSeconds(10),
                Instant.now().plusSeconds(60));

        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger rejectedTooLow = new AtomicInteger();
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String bidderId = "bidder-" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        biddingService.placeBid(auctionId, bidderId, new BigDecimal("500.00"));
                        accepted.incrementAndGet();
                    } catch (BidTooLowException e) {
                        rejectedTooLow.incrementAndGet();
                    } catch (Throwable t) {
                        unexpectedErrors.add(t);
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        }

        assertThat(unexpectedErrors).isEmpty();
        assertThat(accepted.get()).isEqualTo(1);
        assertThat(rejectedTooLow.get()).isEqualTo(threads - 1);

        Auction state = biddingService.getAuction(auctionId);
        List<Bid> history = biddingService.getBidHistory(auctionId);
        assertThat(state.getBidCount()).isEqualTo(1);
        assertThat(state.getCurrentPrice()).isEqualByComparingTo("500.00");
        assertThat(history).hasSize(1);
        assertThat(history.getFirst().sequenceNumber()).isEqualTo(1L);
        assertThat(history.getFirst().bidderId()).isEqualTo(state.getHighestBidderId());
    }

    @Test
    void simultaneousEscalatingBidsPreserveStrictChronologicalOrderAndHighestWinner() throws Exception {
        int threads = 20;
        UUID auctionId = UUID.randomUUID();
        auctionManagementService.registerAuction(
                auctionId,
                "artist-storm",
                new BigDecimal("100.00"),
                new BigDecimal("100.00"),
                Instant.now().minusSeconds(10),
                Instant.now().plusSeconds(60));

        List<BigDecimal> amounts = new ArrayList<>();
        for (int i = 1; i <= threads; i++) {
            amounts.add(BigDecimal.valueOf(100 + i).setScale(2));
        }
        Collections.shuffle(amounts);

        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<BidPlacedResult> results = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String bidderId = "storm-bidder-" + i;
                BigDecimal amount = amounts.get(i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        results.add(biddingService.placeBid(auctionId, bidderId, amount));
                    } catch (BidTooLowException expectedWhenOutraced) {
                        // Normal: a higher bid acquired the row lock first.
                    } catch (Throwable t) {
                        unexpectedErrors.add(t);
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        }

        assertThat(unexpectedErrors).isEmpty();

        Auction state = biddingService.getAuction(auctionId);
        List<Bid> history = biddingService.getBidHistory(auctionId);

        assertThat(history).hasSameSizeAs(results);
        assertThat(state.getBidCount()).isEqualTo(history.size());
        // The maximum bid ($120.00) can never be outraced, so it MUST win.
        assertThat(state.getCurrentPrice()).isEqualByComparingTo("120.00");
        assertThat(history.getLast().amount()).isEqualByComparingTo("120.00");
        assertThat(history.getLast().bidderId()).isEqualTo(state.getHighestBidderId());

        // Strict chronological ordering: contiguous sequence 1..N, strictly increasing amounts, non-decreasing timestamps.
        for (int i = 0; i < history.size(); i++) {
            Bid current = history.get(i);
            assertThat(current.sequenceNumber()).isEqualTo(i + 1L);
            if (i > 0) {
                Bid prev = history.get(i - 1);
                assertThat(current.amount()).isGreaterThan(prev.amount());
                assertThat(current.serverTimestampUtc()).isAfterOrEqualTo(prev.serverTimestampUtc());
            }
        }
    }

    @Test
    void lastSecondDeadlineStormNeverAcceptsBidAtOrAfterServerUtcEndTime() throws Exception {
        int threads = 16;
        UUID auctionId = UUID.randomUUID();
        Instant endTimeUtc = Instant.now().plusMillis(350);
        auctionManagementService.registerAuction(
                auctionId,
                "artist-deadline",
                new BigDecimal("100.00"),
                new BigDecimal("100.00"),
                Instant.now().minusSeconds(10),
                endTimeUtc);

        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger expiredRejections = new AtomicInteger();
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int idx = i;
                BigDecimal amount = BigDecimal.valueOf(200 + idx).setScale(2);
                long delayMs = (idx % 4) * 150L; // 0ms, 150ms, 300ms, 450ms -> straddles the 350ms cutoff
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        if (delayMs > 0) {
                            Thread.sleep(delayMs);
                        }
                        biddingService.placeBid(auctionId, "deadline-bidder-" + idx, amount);
                    } catch (AuctionNotOpenException e) {
                        expiredRejections.incrementAndGet();
                    } catch (BidTooLowException expected) {
                        // Outraced by higher bid before deadline.
                    } catch (Throwable t) {
                        unexpectedErrors.add(t);
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        }

        assertThat(unexpectedErrors).isEmpty();

        Auction finalState = biddingService.getAuction(auctionId);
        List<Bid> history = biddingService.getBidHistory(auctionId);
        assertThat(history).isNotEmpty();
        // Anti-sniping (M9): last-second valid bids extend endTimeUtc to at least serverTimestampUtc + 3s.
        assertThat(finalState.getEndTimeUtc()).isAfter(endTimeUtc);
        assertThat(history).allSatisfy(bid -> assertThat(bid.serverTimestampUtc()).isBefore(finalState.getEndTimeUtc()));

        // Wait until the extended deadline actually passes -> any subsequent bid MUST be rejected as AUCTION_EXPIRED.
        long remainingMs = Math.max(0L, finalState.getEndTimeUtc().toEpochMilli() - Instant.now().toEpochMilli()) + 150L;
        Thread.sleep(remainingMs);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
                biddingService.placeBid(auctionId, "late-bidder", new BigDecimal("999.00"))))
                .isInstanceOf(AuctionNotOpenException.class);
    }
}
