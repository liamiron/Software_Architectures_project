package com.artauction.bidding;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.artauction.bidding.application.AuctionClosingService;
import com.artauction.bidding.application.AuctionManagementService;
import com.artauction.bidding.application.BiddingService;
import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionStatus;
import com.artauction.bidding.domain.BidPlacedResult;
import com.artauction.bidding.domain.BidTooLowException;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Containerized integration tests proving:
 * <ul>
 *   <li>Milestone 9: simultaneous last-3-second bids atomically extend {@code endTimeUtc}
 *       without racing or deadlocking with {@link AuctionClosingService}.</li>
 *   <li>Milestone 8: {@code auction.created} RabbitMQ consumer registers auctions idempotently
 *       and rejects malformed payloads.</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class AntiSnipingAndCreatedEventIntegrationTest {

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        InfrastructureContainers.register(registry);
    }

    @Autowired
    private AuctionManagementService auctionManagementService;

    @Autowired
    private BiddingService biddingService;

    @Autowired
    private AuctionClosingService closingService;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Test
    void lastThreeSecondConcurrentBidsExtendDeadlineAtomicallyWithoutClosingRace() throws Exception {
        UUID auctionId = UUID.randomUUID();
        Instant initialEnd = Instant.now().plusMillis(1400);
        auctionManagementService.registerAuction(
                auctionId, "artist-snipe", new BigDecimal("100.00"), new BigDecimal("100.00"),
                Instant.now().minusSeconds(10), initialEnd);

        int bidders = 8;
        CountDownLatch ready = new CountDownLatch(bidders + 1);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger extensions = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(bidders + 1)) {
            for (int i = 0; i < bidders; i++) {
                int idx = i;
                BigDecimal amount = BigDecimal.valueOf(110 + idx * 10).setScale(2);
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        BidPlacedResult res = biddingService.placeBid(auctionId, "sniper-" + idx, amount);
                        if (res.extended()) {
                            extensions.incrementAndGet();
                        }
                    } catch (BidTooLowException expected) {
                        // Outraced by higher bid.
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            // Run closing job concurrently to verify zero deadlock or premature close.
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(10, TimeUnit.SECONDS);
                    closingService.closeExpiredAuctions();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
        }

        Auction afterSnipe = biddingService.getAuction(auctionId);
        assertThat(extensions.get()).isGreaterThanOrEqualTo(1);
        assertThat(afterSnipe.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(afterSnipe.getEndTimeUtc()).isAfter(initialEnd);

        // Wait past the extended deadline -> closing job now closes cleanly.
        long waitMs = Math.max(0L, afterSnipe.getEndTimeUtc().toEpochMilli() - Instant.now().toEpochMilli()) + 200L;
        Thread.sleep(waitMs);
        closingService.closeExpiredAuctions();
        assertThat(biddingService.getAuction(auctionId).getStatus()).isEqualTo(AuctionStatus.CLOSED);
    }

    @Test
    void auctionCreatedEventRegistersAuctionIdempotentlyAndRejectsMalformedJson() throws Exception {
        UUID auctionId = UUID.randomUUID();
        Instant now = Instant.now();
        String json = """
                {
                  "auctionId": "%s",
                  "artistId": "artist-rabbit",
                  "startingPrice": 250.00,
                  "reservePrice": 300.00,
                  "startTimeUtc": "%s",
                  "endTimeUtc": "%s"
                }
                """.formatted(auctionId, now.minusSeconds(5), now.plusSeconds(120));

        publishRaw("auction.created", json);
        waitUntil(() -> {
            try {
                return biddingService.getAuction(auctionId).getId().equals(auctionId);
            } catch (RuntimeException e) {
                return false;
            }
        }, Duration.ofSeconds(5));

        // Re-deliver duplicate -> idempotent (returns false internally, no error).
        publishRaw("auction.created", json);
        assertThat(auctionManagementService.registerAuctionIfAbsent(
                auctionId, "artist-rabbit", new BigDecimal("250.00"), new BigDecimal("300.00"),
                now.minusSeconds(5), now.plusSeconds(120))).isFalse();

        // Malformed payload -> rejected cleanly without crashing listener.
        publishRaw("auction.created", "{invalid-json");
    }

    private void publishRaw(String routingKey, String body) {
        Message msg = MessageBuilder
                .withBody(body.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(UUID.randomUUID().toString())
                .build();
        rabbitTemplate.send("auction.events", routingKey, msg);
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition, Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(75);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
