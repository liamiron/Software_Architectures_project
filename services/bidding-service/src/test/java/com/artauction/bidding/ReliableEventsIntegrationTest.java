package com.artauction.bidding;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.artauction.bidding.application.AuctionClosingService;
import com.artauction.bidding.application.AuctionManagementService;
import com.artauction.bidding.application.BiddingService;
import com.artauction.bidding.application.OutboxRelay;
import com.artauction.bidding.domain.AuctionStatus;
import com.artauction.bidding.domain.BiddingEvents;
import com.artauction.bidding.domain.EventPublisher;
import com.artauction.bidding.domain.OutboxEvent;
import com.artauction.bidding.domain.OutboxRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Real PostgreSQL + RabbitMQ integration tests for Milestone 3:
 * <ul>
 *   <li>Transactional outbox delivery for all 4 event contracts.</li>
 *   <li>Zero data loss when broker publishing fails and recovers.</li>
 *   <li>Dead Letter Exchange ({@code auction.events.dlx}) -> {@code auction.events.dlq} routing.</li>
 * </ul>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "bidding.outbox.poll-interval-ms=3600000",
                "bidding.closing.poll-interval-ms=3600000"
        })
class ReliableEventsIntegrationTest {

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        InfrastructureContainers.register(registry);
    }

    @Autowired
    private AuctionManagementService auctionManagementService;

    @Autowired
    private BiddingService biddingService;

    @Autowired
    private AuctionClosingService auctionClosingService;

    @Autowired
    private OutboxRelay outboxRelay;

    @Autowired
    private OutboxRepository outboxRepository;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private Clock clock;

    @Test
    void publishesAllFourDomainEventsThroughTransactionalOutbox() throws Exception {
        String queueName = "bidding.test.events." + UUID.randomUUID();
        TopicExchange exchange = new TopicExchange("auction.events", true, false);
        Queue testQueue = QueueBuilder.durable(queueName).quorum().build();
        amqpAdmin.declareQueue(testQueue);
        for (String key : new String[]{
                BiddingEvents.BID_PLACED,
                BiddingEvents.BID_OUTBID,
                BiddingEvents.AUCTION_ENDING_SOON,
                BiddingEvents.AUCTION_CLOSED}) {
            amqpAdmin.declareBinding(BindingBuilder.bind(testQueue).to(exchange).with(key));
        }

        try {
            UUID auctionId = UUID.randomUUID();
            Instant now = clock.instant();
            Instant endTime = now.plusMillis(1200);
            auctionManagementService.registerAuction(
                    auctionId, "artist-m3", new BigDecimal("100.00"), new BigDecimal("150.00"),
                    now.minusSeconds(10), endTime);

            biddingService.placeBid(auctionId, "collector-1", new BigDecimal("120.00"));
            biddingService.placeBid(auctionId, "collector-2", new BigDecimal("180.00"));

            auctionClosingService.processEndingSoon();
            outboxRelay.relayBatch();

            // Wait past the 5s soft-close extended endTimeUtc so server-side UTC closing triggers.
            Thread.sleep(5300);
            auctionClosingService.closeExpiredAuctions();
            outboxRelay.relayBatch();

            assertThat(biddingService.getAuction(auctionId).getStatus()).isEqualTo(AuctionStatus.CLOSED);
            assertThat(biddingService.getAuction(auctionId).getClosedAtUtc()).isNotNull();

            // Collect messages for this auctionId from RabbitMQ.
            Map<String, String> receivedByRoutingKey = new HashMap<>();
            long deadline = System.currentTimeMillis() + 8000;
            while (receivedByRoutingKey.size() < 4 && System.currentTimeMillis() < deadline) {
                Message msg = rabbitTemplate.receive(queueName, 500);
                if (msg == null) {
                    outboxRelay.relayBatch();
                    continue;
                }
                String body = new String(msg.getBody(), StandardCharsets.UTF_8);
                if (auctionId.toString().equals(JsonPath.read(body, "$.auctionId"))) {
                    receivedByRoutingKey.put(msg.getMessageProperties().getReceivedRoutingKey(), body);
                }
            }

            assertThat(receivedByRoutingKey).containsKeys(
                    BiddingEvents.BID_PLACED,
                    BiddingEvents.BID_OUTBID,
                    BiddingEvents.AUCTION_ENDING_SOON,
                    BiddingEvents.AUCTION_CLOSED);

            String outbidJson = receivedByRoutingKey.get(BiddingEvents.BID_OUTBID);
            assertThat((String) JsonPath.read(outbidJson, "$.previousBidderId")).isEqualTo("collector-1");
            assertThat(((Number) JsonPath.read(outbidJson, "$.newAmount")).doubleValue()).isEqualTo(180.0);

            String closedJson = receivedByRoutingKey.get(BiddingEvents.AUCTION_CLOSED);
            assertThat((String) JsonPath.read(closedJson, "$.winnerId")).isEqualTo("collector-2");
            assertThat(((Number) JsonPath.read(closedJson, "$.finalPrice")).doubleValue()).isEqualTo(180.0);
            assertThat((Boolean) JsonPath.read(closedJson, "$.reserveMet")).isTrue();
            assertThat((String) JsonPath.read(closedJson, "$.closedAtUtc")).isNotBlank();
        } finally {
            amqpAdmin.deleteQueue(queueName);
        }
    }

    @Test
    void failedPublishLeavesOutboxRowUnpublishedAndRecoversWithZeroDataLoss() {
        String queueName = "bidding.test.recovery." + UUID.randomUUID();
        TopicExchange exchange = new TopicExchange("auction.events", true, false);
        Queue testQueue = QueueBuilder.durable(queueName).quorum().build();
        amqpAdmin.declareQueue(testQueue);
        amqpAdmin.declareBinding(BindingBuilder.bind(testQueue).to(exchange).with(BiddingEvents.BID_PLACED));

        try {
            // Drain any pre-existing events first.
            outboxRelay.relayBatch();

            UUID auctionId = UUID.randomUUID();
            String payload = "{\"auctionId\":\"" + auctionId + "\",\"amount\":250.00}";
            outboxRepository.save(OutboxEvent.pending(auctionId, BiddingEvents.BID_PLACED, payload, clock.instant()));

            // Simulate broker outage / crash on first attempt.
            EventPublisher failingPublisher = event -> {
                throw new IllegalStateException("Simulated broker outage");
            };
            OutboxRelay failingRelay = new OutboxRelay(outboxRepository, failingPublisher, clock, 50);
            int publishedOnFailure = failingRelay.relayBatch();
            assertThat(publishedOnFailure).isZero();
            assertThat(outboxRepository.countUnpublished()).isGreaterThanOrEqualTo(1);

            // Recovery: real relay delivers the event with 0% data loss.
            int publishedOnRecovery = outboxRelay.relayBatch();
            assertThat(publishedOnRecovery).isGreaterThanOrEqualTo(1);

            String delivered = null;
            long deadline = System.currentTimeMillis() + 5000;
            while (delivered == null && System.currentTimeMillis() < deadline) {
                Message msg = rabbitTemplate.receive(queueName, 500);
                if (msg != null) {
                    String body = new String(msg.getBody(), StandardCharsets.UTF_8);
                    if (body.contains(auctionId.toString())) {
                        delivered = body;
                    }
                }
            }
            assertThat(delivered).isNotNull();
            assertThat(outboxRepository.countUnpublished()).isZero();
        } finally {
            amqpAdmin.deleteQueue(queueName);
        }
    }

    @Test
    void rejectedMessageRoutesThroughDeadLetterExchangeToDlq() throws Exception {
        String queueName = "bidding.test.dlqsource." + UUID.randomUUID();
        TopicExchange exchange = new TopicExchange("auction.events", true, false);
        Queue dlqBackedQueue = QueueBuilder.durable(queueName)
                .quorum()
                .deadLetterExchange("auction.events.dlx")
                .build();
        amqpAdmin.declareQueue(dlqBackedQueue);
        amqpAdmin.declareBinding(BindingBuilder.bind(dlqBackedQueue).to(exchange).with("bid.placed"));

        try {
            UUID auctionId = UUID.randomUUID();
            Instant now = clock.instant();
            auctionManagementService.registerAuction(
                    auctionId, "artist-dlq", new BigDecimal("100.00"), new BigDecimal("100.00"),
                    now.minusSeconds(10), now.plusSeconds(60));
            biddingService.placeBid(auctionId, "collector-dlq", new BigDecimal("150.00"));
            outboxRelay.relayBatch();

            // Consume and nack with requeue=false so RabbitMQ dead-letters the message.
            Boolean rejected = rabbitTemplate.execute(channel -> {
                long deadline = System.currentTimeMillis() + 5000;
                while (System.currentTimeMillis() < deadline) {
                    var response = channel.basicGet(queueName, false);
                    if (response != null) {
                        String body = new String(response.getBody(), StandardCharsets.UTF_8);
                        if (body.contains(auctionId.toString())) {
                            channel.basicReject(response.getEnvelope().getDeliveryTag(), false);
                            return true;
                        }
                        channel.basicAck(response.getEnvelope().getDeliveryTag(), false);
                    }
                    Thread.sleep(100);
                }
                return false;
            });
            assertThat(rejected).isTrue();

            // Verify the exact rejected message landed in the declarative auction.events.dlq.
            var adminCf = new org.springframework.amqp.rabbit.connection.CachingConnectionFactory(
                    InfrastructureContainers.RABBITMQ.getHost(),
                    InfrastructureContainers.RABBITMQ.getAmqpPort());
            adminCf.setUsername("admin");
            adminCf.setPassword("admin");
            adminCf.setVirtualHost("auction");
            try {
                RabbitTemplate adminTemplate = new RabbitTemplate(adminCf);
                String dlqBody = null;
                long deadline = System.currentTimeMillis() + 5000;
                while (dlqBody == null && System.currentTimeMillis() < deadline) {
                    Message dlqMsg = adminTemplate.receive("auction.events.dlq", 500);
                    if (dlqMsg != null) {
                        String body = new String(dlqMsg.getBody(), StandardCharsets.UTF_8);
                        if (body.contains(auctionId.toString())) {
                            dlqBody = body;
                        }
                    }
                }
                assertThat(dlqBody).isNotNull();
            } finally {
                adminCf.destroy();
            }
        } finally {
            amqpAdmin.deleteQueue(queueName);
        }
    }
}
