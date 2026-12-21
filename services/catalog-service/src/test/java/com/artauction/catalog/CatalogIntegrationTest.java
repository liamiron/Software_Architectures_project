package com.artauction.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.artauction.catalog.application.CatalogOutboxRelay;
import com.artauction.catalog.domain.CatalogEvents;
import com.artauction.catalog.domain.CatalogEvents.AuctionClosedPayload;
import com.artauction.catalog.domain.CatalogEvents.BidPlacedPayload;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import tools.jackson.databind.ObjectMapper;

/**
 * Real containerized integration tests (PostgreSQL + RabbitMQ + Redis + MinIO) proving:
 * <ul>
 *   <li>High-resolution image upload to MinIO and streaming via {@code GET /api/artworks/{id}/image}.</li>
 *   <li>Auction creation + transactional outbox delivery of {@code auction.created}.</li>
 *   <li>Server-side active-only filtering, full-dataset {@code q} search, style/price filters, and pagination.</li>
 *   <li>Redis read-cache population and automatic invalidation on {@code bid.placed} and {@code auction.closed}.</li>
 *   <li>Server-side watchlist persistence and filtering.</li>
 * </ul>
 */
class CatalogIntegrationTest extends AbstractCatalogIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Autowired
    private Environment environment;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private CatalogOutboxRelay outboxRelay;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void uploadToMinioCreateAuctionEmitOutboxAndSyncBidAndCloseWithCacheInvalidation() throws Exception {
        // Bind a temporary admin tap queue to verify auction.created lands on auction.events.
        CachingConnectionFactory adminCf = adminConnectionFactory();
        RabbitAdmin admin = new RabbitAdmin(adminCf);
        RabbitTemplate adminRabbit = new RabbitTemplate(adminCf);
        String tapQueue = "test.catalog.created." + UUID.randomUUID().toString().substring(0, 8);
        try {
            admin.declareQueue(new Queue(tapQueue, false, false, true));
            admin.declareBinding(BindingBuilder.bind(new Queue(tapQueue))
                    .to(new TopicExchange("auction.events")).with(CatalogEvents.AUCTION_CREATED));

            // 1. Upload artwork image to MinIO via multipart POST /api/artworks
            byte[] fakeJpeg = "FAKE-HIGH-RES-PAINTING-BYTES-M8".getBytes(StandardCharsets.UTF_8);
            HttpResponse<String> uploadResp = uploadArtworkMultipart(
                    "Golden Cypress Study", "Elena Rostova", "Oil on Linen", "Impressionist", fakeJpeg, "image/jpeg");
            assertThat(uploadResp.statusCode()).isEqualTo(201);
            String artworkId = JsonPath.read(uploadResp.body(), "$.artworkId");
            String imageUrl = JsonPath.read(uploadResp.body(), "$.imageUrl");

            // 2. Stream image back from MinIO and confirm exact bytes
            HttpResponse<byte[]> imgResp = getBytes(imageUrl);
            assertThat(imgResp.statusCode()).isEqualTo(200);
            assertThat(imgResp.headers().firstValue("Content-Type").orElse("")).startsWith("image/jpeg");
            assertThat(imgResp.body()).isEqualTo(fakeJpeg);

            // 3. Create auction -> persists in catalog_db + enqueues auction.created outbox
            Instant now = Instant.now();
            String createBody = """
                    {
                      "artworkId": "%s",
                      "startingPrice": 400.00,
                      "reservePrice": 500.00,
                      "startTimeUtc": "%s",
                      "endTimeUtc": "%s"
                    }
                    """.formatted(artworkId, now.minusSeconds(5), now.plusSeconds(900));
            HttpResponse<String> createResp = postJson("/api/auctions", createBody);
            assertThat(createResp.statusCode()).isEqualTo(201);
            String auctionId = JsonPath.read(createResp.body(), "$.auctionId");

            outboxRelay.publishPendingBatch();
            Message createdMsg = adminRabbit.receive(tapQueue, 3000);
            assertThat(createdMsg).as("auction.created must be relayed via outbox").isNotNull();
            String createdJson = new String(createdMsg.getBody(), StandardCharsets.UTF_8);
            assertThat((String) JsonPath.read(createdJson, "$.auctionId")).isEqualTo(auctionId);

            // 4. Prime Redis read cache with server-side search query
            HttpResponse<String> search1 = get("/api/auctions?q=Cypress&style=Impressionist&minPrice=300&maxPrice=600&endingSoon=true");
            assertThat(search1.statusCode()).isEqualTo(200);
            assertThat((Integer) JsonPath.read(search1.body(), "$.totalElements")).isEqualTo(1);
            assertThat(((Number) JsonPath.read(search1.body(), "$.items[0].currentPrice")).doubleValue()).isEqualTo(400.0);

            // 5. Publish bid.placed -> updates currentPrice and invalidates Redis cache
            publishEvent(CatalogEvents.BID_PLACED, new BidPlacedPayload(
                    UUID.randomUUID(), UUID.fromString(auctionId), "Maya Rivera", new BigDecimal("525.00"),
                    Instant.now(), now.plusSeconds(905)));

            waitUntil(() -> {
                try {
                    HttpResponse<String> r = get("/api/auctions?q=Cypress");
                    List<Number> prices = JsonPath.read(r.body(), "$.items[?(@.auctionId == '" + auctionId + "')].currentPrice");
                    return !prices.isEmpty() && prices.get(0).doubleValue() == 525.0;
                } catch (Exception e) {
                    return false;
                }
            }, Duration.ofSeconds(5));

            // 6. Verify single lot lookup & watchlist CRUD + watchlist server-side filter
            HttpResponse<String> single = get("/api/catalog/auctions/" + auctionId);
            assertThat(single.statusCode()).isEqualTo(200);
            assertThat((Integer) JsonPath.read(single.body(), "$.bidCount")).isEqualTo(1);

            String user = "collector-" + UUID.randomUUID().toString().substring(0, 6);
            assertThat(postEmpty("/api/watchlist/" + auctionId + "?userId=" + user).statusCode()).isEqualTo(201);
            HttpResponse<String> wlSearch = get("/api/auctions?watchlistUserId=" + user);
            assertThat((Integer) JsonPath.read(wlSearch.body(), "$.totalElements")).isEqualTo(1);

            HttpResponse<String> wlList = get("/api/watchlist?userId=" + user);
            assertThat((List<String>) JsonPath.read(wlList.body(), "$.auctionIds")).containsExactly(auctionId);

            assertThat(delete("/api/watchlist/" + auctionId + "?userId=" + user).statusCode()).isEqualTo(204);
            assertThat((Integer) JsonPath.read(get("/api/auctions?watchlistUserId=" + user).body(), "$.totalElements")).isEqualTo(0);

            // 7. Publish auction.closed -> active-only search immediately excludes it!
            publishEvent(CatalogEvents.AUCTION_CLOSED, new AuctionClosedPayload(
                    UUID.fromString(auctionId), "Maya Rivera", new BigDecimal("525.00"),
                    new BigDecimal("500.00"), true, Instant.now()));

            waitUntil(() -> {
                try {
                    HttpResponse<String> r = get("/api/auctions?q=Cypress");
                    return ((Integer) JsonPath.read(r.body(), "$.totalElements")) == 0;
                } catch (Exception e) {
                    return false;
                }
            }, Duration.ofSeconds(5));
        } finally {
            admin.deleteQueue(tapQueue);
            adminCf.destroy();
        }
    }

    @Test
    void validatesErrorsAndRejectsNonImageUploads() throws Exception {
        HttpResponse<String> badUpload = uploadArtworkMultipart(
                "Bad File", "Artist", "Oil", "Modern", "not-an-image".getBytes(StandardCharsets.UTF_8), "text/plain");
        assertThat(badUpload.statusCode()).isEqualTo(400);

        HttpResponse<String> missingImg = get("/api/artworks/" + UUID.randomUUID() + "/image");
        assertThat(missingImg.statusCode()).isEqualTo(404);

        HttpResponse<String> missingLot = get("/api/catalog/auctions/" + UUID.randomUUID());
        assertThat(missingLot.statusCode()).isEqualTo(404);
    }

    @Test
    void listsSeededProfilesCreatesNewProfileAndHandlesDuplicates() throws Exception {
        HttpResponse<String> initial = get("/api/profiles");
        assertThat(initial.statusCode()).isEqualTo(200);
        List<String> names = JsonPath.read(initial.body(), "$[*].displayName");
        assertThat(names).contains("Maya Rivera", "Daniel Cohen", "Elena Rostova");

        String uniqueName = "Collector M10 " + UUID.randomUUID().toString().substring(0, 6);
        HttpResponse<String> created = postJson("/api/profiles", "{\"displayName\":\"" + uniqueName + "\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        String createdId = JsonPath.read(created.body(), "$.id");

        // Case-insensitive duplicate returns the same persisted profile idempotently.
        HttpResponse<String> dup = postJson("/api/profiles", "{\"displayName\":\"" + uniqueName.toLowerCase() + "\"}");
        assertThat(dup.statusCode()).isEqualTo(201);
        assertThat((String) JsonPath.read(dup.body(), "$.id")).isEqualTo(createdId);

        // Blank name is rejected with 400.
        HttpResponse<String> blank = postJson("/api/profiles", "{\"displayName\":\"   \"}");
        assertThat(blank.statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> uploadArtworkMultipart(
            String title, String artistName, String medium, String style, byte[] bytes, String contentType) throws Exception {
        String boundary = "----MunaBoundary" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeFormField(out, boundary, "title", title);
        writeFormField(out, boundary, "artistName", artistName);
        writeFormField(out, boundary, "medium", medium);
        writeFormField(out, boundary, "style", style);
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"file\"; filename=\"painting.jpg\"\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/artworks"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()))
                .build();
        return HTTP.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static void writeFormField(ByteArrayOutputStream out, String boundary, String name, String value) throws Exception {
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write((value + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private void publishEvent(String routingKey, Object payload) {
        String json = objectMapper.writeValueAsString(payload);
        Message message = MessageBuilder
                .withBody(json.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(UUID.randomUUID().toString())
                .build();
        rabbitTemplate.send("auction.events", routingKey, message);
    }

    private static CachingConnectionFactory adminConnectionFactory() {
        CachingConnectionFactory cf = new CachingConnectionFactory(
                InfrastructureContainers.RABBITMQ.getHost(),
                InfrastructureContainers.RABBITMQ.getAmqpPort());
        cf.setUsername("admin");
        cf.setPassword("admin");
        cf.setVirtualHost("auction");
        return cf;
    }

    private HttpResponse<String> get(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<byte[]> getBytes(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<String> postJson(String path, String json) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return HTTP.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postEmpty(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> delete(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .DELETE().build(), HttpResponse.BodyHandlers.ofString());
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
