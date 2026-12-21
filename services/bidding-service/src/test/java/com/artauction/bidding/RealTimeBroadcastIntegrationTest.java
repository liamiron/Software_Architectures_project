package com.artauction.bidding;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.artauction.bidding.application.AuctionClosingService;
import com.artauction.bidding.application.AuctionManagementService;
import com.artauction.bidding.domain.AuctionRealtimeUpdate;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Multi-replica stateless real-time broadcast proof (ADR-003):
 * starts TWO independent bidding-service instances backed by the same PostgreSQL + Redis,
 * connects a WebSocket viewer to Replica B, places a bid on Replica A, and asserts that
 * Replica B delivers the live update through Redis Pub/Sub.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "bidding.outbox.poll-interval-ms=3600000",
                "bidding.closing.poll-interval-ms=3600000"
        })
class RealTimeBroadcastIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        InfrastructureContainers.register(registry);
    }

    @Autowired
    private Environment replicaAEnv;

    @Autowired
    private AuctionManagementService auctionManagementService;

    @Autowired
    private AuctionClosingService auctionClosingService;

    @Test
    void bidAndCloseOnReplicaABroadcastToWebSocketViewerConnectedToReplicaB() throws Exception {
        // Boot a completely independent second replica (Replica B) sharing the same DB + Redis.
        // Command-line args take highest precedence over application.yml defaults.
        try (ConfigurableApplicationContext replicaB = new SpringApplicationBuilder(BiddingServiceApplication.class)
                .run(
                        "--server.port=0",
                        "--spring.datasource.url=" + InfrastructureContainers.jdbcUrl("bidding"),
                        "--spring.datasource.username=bidding_user",
                        "--spring.datasource.password=bidding_pw",
                        "--spring.rabbitmq.host=" + InfrastructureContainers.RABBITMQ.getHost(),
                        "--spring.rabbitmq.port=" + InfrastructureContainers.RABBITMQ.getAmqpPort(),
                        "--spring.rabbitmq.username=bidding",
                        "--spring.rabbitmq.password=bidding_pw",
                        "--spring.rabbitmq.virtual-host=auction",
                        "--spring.data.redis.host=" + InfrastructureContainers.REDIS.getHost(),
                        "--spring.data.redis.port=" + InfrastructureContainers.REDIS.getMappedPort(6379),
                        "--bidding.outbox.poll-interval-ms=3600000",
                        "--bidding.closing.poll-interval-ms=3600000")) {

            UUID auctionId = UUID.randomUUID();
            Instant now = Instant.now();
            auctionManagementService.registerAuction(
                    auctionId, "artist-ws", new BigDecimal("100.00"), new BigDecimal("150.00"),
                    now.minusSeconds(10), now.plusMillis(2500));

            String portA = replicaAEnv.getRequiredProperty("local.server.port");
            String portB = replicaB.getEnvironment().getRequiredProperty("local.server.port");
            assertThat(portB).isNotEqualTo(portA);

            BlockingQueue<String> received = new LinkedBlockingQueue<>();
            StringBuilder buffer = new StringBuilder();
            WebSocket ws = HTTP.newWebSocketBuilder()
                    .buildAsync(URI.create("ws://localhost:" + portB + "/ws/auctions/" + auctionId),
                            new WebSocket.Listener() {
                                @Override
                                public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                                    buffer.append(data);
                                    if (last) {
                                        received.offer(buffer.toString());
                                        buffer.setLength(0);
                                    }
                                    webSocket.request(1);
                                    return null;
                                }
                            })
                    .get(5, TimeUnit.SECONDS);

            try {
                // 1. Initial snapshot arrives immediately on connect.
                String snapshot = received.poll(5, TimeUnit.SECONDS);
                assertThat(snapshot).isNotNull();
                assertThat((String) JsonPath.read(snapshot, "$.type")).isEqualTo(AuctionRealtimeUpdate.TYPE_SNAPSHOT);
                assertThat(((Number) JsonPath.read(snapshot, "$.currentPrice")).doubleValue()).isEqualTo(100.0);

                // 2. Place a bid on Replica A -> viewer on Replica B receives BID_PLACED via Redis Pub/Sub.
                HttpRequest bidReq = HttpRequest.newBuilder(
                                URI.create("http://localhost:" + portA + "/api/auctions/" + auctionId + "/bids"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"bidderId\":\"viewer-test\",\"amount\":165.00}"))
                        .build();
                HttpResponse<String> bidResp = HTTP.send(bidReq, HttpResponse.BodyHandlers.ofString());
                assertThat(bidResp.statusCode()).isEqualTo(201);

                String bidUpdate = received.poll(5, TimeUnit.SECONDS);
                assertThat(bidUpdate).isNotNull();
                assertThat((String) JsonPath.read(bidUpdate, "$.type")).isEqualTo(AuctionRealtimeUpdate.TYPE_BID_PLACED);
                assertThat(((Number) JsonPath.read(bidUpdate, "$.currentPrice")).doubleValue()).isEqualTo(165.0);
                assertThat((String) JsonPath.read(bidUpdate, "$.highestBidderId")).isEqualTo("viewer-test");
                assertThat(((Number) JsonPath.read(bidUpdate, "$.sequenceNumber")).longValue()).isEqualTo(1L);

                // 3. Rejected bid on Replica A must NOT broadcast anything.
                HttpRequest lowReq = HttpRequest.newBuilder(
                                URI.create("http://localhost:" + portA + "/api/auctions/" + auctionId + "/bids"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"bidderId\":\"low-bidder\",\"amount\":120.00}"))
                        .build();
                assertThat(HTTP.send(lowReq, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(409);
                assertThat(received.poll(300, TimeUnit.MILLISECONDS)).isNull();

                // 4. Close expired auction on Replica A (after the 5s soft-close extension) -> Replica B receives AUCTION_CLOSED.
                Thread.sleep(5300);
                assertThat(auctionClosingService.closeExpiredAuctions()).isGreaterThanOrEqualTo(1);

                String closeUpdate = received.poll(5, TimeUnit.SECONDS);
                assertThat(closeUpdate).isNotNull();
                assertThat((String) JsonPath.read(closeUpdate, "$.type")).isEqualTo(AuctionRealtimeUpdate.TYPE_AUCTION_CLOSED);
                assertThat((String) JsonPath.read(closeUpdate, "$.status")).isEqualTo("CLOSED");
            } finally {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
            }
        }
    }
}
