package com.artauction.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.artauction.notification.application.NotificationService;
import com.artauction.notification.domain.Notification;
import com.artauction.notification.domain.NotificationEvents;
import com.artauction.notification.domain.NotificationEvents.AuctionClosedPayload;
import com.artauction.notification.domain.NotificationEvents.AuctionEndingSoonPayload;
import com.artauction.notification.domain.NotificationEvents.UserOutbidPayload;
import com.artauction.notification.domain.NotificationRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end containerized integration tests proving:
 * <ul>
 *   <li>RabbitMQ consumption of {@code bid.outbid}, {@code auction.ending_soon}, and {@code auction.closed}.</li>
 *   <li>Real-time WebSocket alert delivery in {@code < 1s} via Redis Pub/Sub.</li>
 *   <li>Zero fan-out write amplification for {@code auction.ending_soon} (1 shared broadcast row).</li>
 *   <li>Idempotency on duplicate RabbitMQ deliveries.</li>
 *   <li>Dead Letter Queue routing ({@code auction.events.dlq}) on malformed payloads.</li>
 *   <li>REST feed, read-state updates, and retention pruning.</li>
 * </ul>
 */
class NotificationIntegrationTest extends AbstractNotificationIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private Environment environment;

    @Autowired
    private RedisMessageListenerContainer redisListenerContainer;

    @Test
    void outbidEventPersistsAndPushesOverWebSocketWithinOneSecondAndIsIdempotent() throws Exception {
        waitUntil(redisListenerContainer::isListening, Duration.ofSeconds(5));

        // Warm up the RabbitMQ -> JPA -> Redis pipeline once so the < 1s SLO measures steady-state latency
        // rather than first-call Hibernate/Lettuce JIT initialization inside the test container.
        String warmupId = "warmup-" + UUID.randomUUID();
        publishEvent(NotificationEvents.BID_OUTBID, warmupId,
                new UserOutbidPayload(UUID.randomUUID(), "warmup-user", BigDecimal.TEN, Instant.now()));
        waitUntil(() -> notificationRepository.findBySourceEventId(warmupId).isPresent(), Duration.ofSeconds(5));

        String userId = "Maya Rivera " + UUID.randomUUID().toString().substring(0, 6);
        UUID auctionId = UUID.randomUUID();
        String eventId = UUID.randomUUID().toString();

        BlockingQueue<String> received = new LinkedBlockingQueue<>();
        WebSocket ws = openWebSocket(userId, received);
        try {
            UserOutbidPayload payload = new UserOutbidPayload(
                    auctionId, userId, new BigDecimal("1550.00"), Instant.now());

            long startNanos = System.nanoTime();
            publishEvent(NotificationEvents.BID_OUTBID, eventId, payload);

            String wsFrame = received.poll(1, TimeUnit.SECONDS);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

            assertThat(wsFrame).as("WebSocket outbid push must arrive within 1s").isNotNull();
            assertThat(elapsedMs).isLessThan(1000L);
            assertThat((String) JsonPath.read(wsFrame, "$.eventType")).isEqualTo("NOTIFICATION_CREATED");
            assertThat((String) JsonPath.read(wsFrame, "$.type")).isEqualTo("USER_OUTBID");
            assertThat((String) JsonPath.read(wsFrame, "$.auctionId")).isEqualTo(auctionId.toString());
            assertThat((String) JsonPath.read(wsFrame, "$.recipientId")).isEqualTo(userId);

            // Re-deliver the exact same eventId -> must be idempotent (no duplicate row or duplicate push).
            publishEvent(NotificationEvents.BID_OUTBID, eventId, payload);
            assertThat(received.poll(350, TimeUnit.MILLISECONDS)).isNull();

            // Verify REST feed & read state lifecycle.
            HttpResponse<String> feed = get("/api/notifications?userId=" + encode(userId));
            assertThat(feed.statusCode()).isEqualTo(200);
            assertThat((Integer) JsonPath.read(feed.body(), "$.unreadCount")).isEqualTo(1);
            String notificationId = JsonPath.read(feed.body(), "$.notifications[0].id");

            HttpResponse<String> markRead = post("/api/notifications/" + notificationId + "/read?userId=" + encode(userId));
            assertThat(markRead.statusCode()).isEqualTo(200);
            assertThat((Boolean) JsonPath.read(markRead.body(), "$.read")).isTrue();

            HttpResponse<String> afterRead = get("/api/notifications?userId=" + encode(userId));
            assertThat((Integer) JsonPath.read(afterRead.body(), "$.unreadCount")).isEqualTo(0);
        } finally {
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
        }
    }

    @Test
    void endingSoonStoresSingleBroadcastRowAndPushesToConnectedCollectors() throws Exception {
        String userA = "collector-a-" + UUID.randomUUID().toString().substring(0, 6);
        String userB = "collector-b-" + UUID.randomUUID().toString().substring(0, 6);
        UUID auctionId = UUID.randomUUID();
        String eventId = UUID.randomUUID().toString();

        BlockingQueue<String> queueA = new LinkedBlockingQueue<>();
        BlockingQueue<String> queueB = new LinkedBlockingQueue<>();
        WebSocket wsA = openWebSocket(userA, queueA);
        WebSocket wsB = openWebSocket(userB, queueB);
        try {
            AuctionEndingSoonPayload payload = new AuctionEndingSoonPayload(
                    auctionId, Instant.now().plusSeconds(120), new BigDecimal("2100.00"));
            publishEvent(NotificationEvents.AUCTION_ENDING_SOON, eventId, payload);

            String frameA = queueA.poll(2, TimeUnit.SECONDS);
            String frameB = queueB.poll(2, TimeUnit.SECONDS);
            assertThat(frameA).isNotNull();
            assertThat(frameB).isNotNull();
            assertThat((Boolean) JsonPath.read(frameA, "$.broadcast")).isTrue();
            assertThat((String) JsonPath.read(frameB, "$.type")).isEqualTo("AUCTION_ENDING_SOON");

            // Confirm only ONE shared row exists for this event (recipientId = ALL).
            Notification stored = notificationRepository.findBySourceEventId(eventId).orElseThrow();
            assertThat(stored.isBroadcast()).isTrue();
            assertThat(stored.getRecipientId()).isEqualTo(Notification.BROADCAST_RECIPIENT);
        } finally {
            wsA.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
            wsB.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
        }
    }

    @Test
    void auctionClosedNotifiesWinnerAndHandlesReserveNotMetAndMarkAllRead() throws Exception {
        String winner = "winner-" + UUID.randomUUID().toString().substring(0, 6);
        UUID wonAuctionId = UUID.randomUUID();
        UUID reserveNotMetAuctionId = UUID.randomUUID();

        publishEvent(NotificationEvents.AUCTION_CLOSED, UUID.randomUUID().toString(),
                new AuctionClosedPayload(wonAuctionId, winner, new BigDecimal("3200"), new BigDecimal("2500"), true, Instant.now()));
        publishEvent(NotificationEvents.AUCTION_CLOSED, UUID.randomUUID().toString(),
                new AuctionClosedPayload(reserveNotMetAuctionId, winner, new BigDecimal("900"), new BigDecimal("1500"), false, Instant.now()));
        // Auction closed with no bids -> ignored gracefully.
        publishEvent(NotificationEvents.AUCTION_CLOSED, UUID.randomUUID().toString(),
                new AuctionClosedPayload(UUID.randomUUID(), null, new BigDecimal("500"), new BigDecimal("500"), false, Instant.now()));

        waitUntil(() -> notificationService.getUnreadCount(winner) == 2, Duration.ofSeconds(4));

        HttpResponse<String> feed = get("/api/notifications?userId=" + encode(winner));
        List<String> titles = JsonPath.read(feed.body(), "$.notifications[?(@.recipientId == '" + winner + "')].title");
        assertThat(titles).contains("You won the auction!", "Auction closed — reserve not met");

        HttpResponse<String> markAll = post("/api/notifications/read-all?userId=" + encode(winner));
        assertThat(markAll.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(markAll.body(), "$.updatedCount")).isEqualTo(2);
        assertThat(notificationService.getUnreadCount(winner)).isZero();
    }

    @Test
    void malformedEventIsRoutedToDeadLetterQueue() {
        String poisonId = "poison-" + UUID.randomUUID();
        Message poison = MessageBuilder
                .withBody("{not-valid-json".getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(poisonId)
                .build();

        rabbitTemplate.send("auction.events", NotificationEvents.BID_OUTBID, poison);

        CachingConnectionFactory adminCf = new CachingConnectionFactory(
                InfrastructureContainers.RABBITMQ.getHost(),
                InfrastructureContainers.RABBITMQ.getAmqpPort());
        adminCf.setUsername("admin");
        adminCf.setPassword("admin");
        adminCf.setVirtualHost("auction");
        try {
            RabbitTemplate adminRabbit = new RabbitTemplate(adminCf);
            boolean landedInDlq = false;
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline) {
                Message dlqMsg = adminRabbit.receive("auction.events.dlq", 250);
                if (dlqMsg != null && poisonId.equals(dlqMsg.getMessageProperties().getMessageId())) {
                    landedInDlq = true;
                    break;
                }
            }
            assertThat(landedInDlq).as("Malformed notification event must land in auction.events.dlq").isTrue();
        } finally {
            adminCf.destroy();
        }
    }

    @Test
    void apiValidatesErrorsAndPrunesOldNotifications() throws Exception {
        HttpResponse<String> badReq = get("/api/notifications?userId=%20");
        assertThat(badReq.statusCode()).isEqualTo(400);

        HttpResponse<String> notFound = post("/api/notifications/" + UUID.randomUUID() + "/read?userId=someone");
        assertThat(notFound.statusCode()).isEqualTo(404);

        // Save an old notification and verify retention pruning removes it.
        Notification old = Notification.userOutbid(
                "old-" + UUID.randomUUID(), "prune-user", UUID.randomUUID(), BigDecimal.TEN,
                Instant.now().minus(Duration.ofDays(45)));
        notificationRepository.save(old);

        int pruned = notificationService.pruneOlderThan(Duration.ofDays(30));
        assertThat(pruned).isGreaterThanOrEqualTo(1);
        assertThat(notificationRepository.findById(old.getId())).isEmpty();
    }

    private void publishEvent(String routingKey, String messageId, Object payload) {
        String json = objectMapper.writeValueAsString(payload);
        Message message = MessageBuilder
                .withBody(json.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(messageId)
                .build();
        rabbitTemplate.send("auction.events", routingKey, message);
    }

    private WebSocket openWebSocket(String userId, BlockingQueue<String> inbox) throws InterruptedException {
        String port = environment.getRequiredProperty("local.server.port");
        URI uri = URI.create("ws://localhost:" + port + "/ws/notifications/" + encode(userId));
        BlockingQueue<String> handshake = new LinkedBlockingQueue<>();
        WebSocket ws = HTTP.newWebSocketBuilder()
                .buildAsync(uri, new WebSocket.Listener() {
                    private final StringBuilder buffer = new StringBuilder();

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        buffer.append(data);
                        if (last) {
                            String frame = buffer.toString();
                            buffer.setLength(0);
                            if (frame.contains("\"CONNECTED\"")) {
                                handshake.offer(frame);
                            } else {
                                inbox.offer(frame);
                            }
                        }
                        webSocket.request(1);
                        return CompletableFuture.completedFuture(null);
                    }
                })
                .join();
        assertThat(handshake.poll(3, TimeUnit.SECONDS)).isNotNull();
        return ws;
    }

    private HttpResponse<String> get(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        return HTTP.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition, Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(50);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
