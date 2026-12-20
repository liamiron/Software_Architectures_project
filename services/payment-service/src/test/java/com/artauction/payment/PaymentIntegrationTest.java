package com.artauction.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * End-to-end PostgreSQL + RabbitMQ integration tests for payment-service:
 * <ul>
 *   <li>Consumes {@code auction.closed} from RabbitMQ idempotently (duplicates ignored).</li>
 *   <li>Simulates card decline -> retry -> approval -> idempotent repeat confirmation (no double-charge).</li>
 *   <li>Proves {@code payment_audit_log} is strictly append-only at the PostgreSQL trigger level.</li>
 * </ul>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "payment.mock.processing-delay-ms=5")
class PaymentIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        InfrastructureContainers.register(registry);
    }

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Environment environment;

    @Test
    void consumesAuctionClosedIdempotentlyHandlesDeclineRetryAndPreventsDoubleCharge() throws Exception {
        UUID auctionId = UUID.randomUUID();
        String eventJson = """
                {
                  "auctionId": "%s",
                  "winnerId": "Maya Rivera",
                  "finalPrice": 1550.00,
                  "reservePrice": 1450.00,
                  "reserveMet": true,
                  "closedAtUtc": "%s"
                }
                """.formatted(auctionId, Instant.now());

        // Publish duplicate auction.closed events to prove idempotency.
        rabbitTemplate.convertAndSend("auction.events", "auction.closed", eventJson);
        rabbitTemplate.convertAndSend("auction.events", "auction.closed", eventJson);

        // Wait for consumer to create the single PENDING_CHECKOUT record.
        HttpResponse<String> initial = waitForPayment(auctionId);
        assertThat(initial.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(initial.body(), "$.status")).isEqualTo("PENDING_CHECKOUT");
        assertThat((String) JsonPath.read(initial.body(), "$.winnerId")).isEqualTo("Maya Rivera");

        // Wrong buyer is rejected with 409 NOT_AUCTION_WINNER.
        HttpResponse<String> wrongBuyer = post("/api/payments/" + auctionId + "/confirm", """
                { "buyerId": "Other User", "paymentMethod": "Visa •••• 4242" }
                """);
        assertThat(wrongBuyer.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(wrongBuyer.body(), "$.code")).isEqualTo("NOT_AUCTION_WINNER");

        // Attempt 1: simulated decline card -> FAILED + audit entry.
        HttpResponse<String> declined = post("/api/payments/" + auctionId + "/confirm", """
                { "buyerId": "Maya Rivera", "paymentMethod": "Test Card •••• 0002 (Decline)" }
                """);
        assertThat(declined.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(declined.body(), "$.status")).isEqualTo("FAILED");
        assertThat((String) JsonPath.read(declined.body(), "$.failureReason")).contains("declined");

        // Attempt 2: valid card -> COMPLETED + providerReference.
        HttpResponse<String> approved = post("/api/payments/" + auctionId + "/confirm", """
                { "buyerId": "Maya Rivera", "paymentMethod": "Visa •••• 4242" }
                """);
        assertThat(approved.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(approved.body(), "$.status")).isEqualTo("COMPLETED");
        String ref = JsonPath.read(approved.body(), "$.providerReference");
        assertThat(ref).startsWith("MUNA-TX-");

        // Attempt 3 (repeat click / idempotency): returns exact same reference and does NOT double-charge.
        HttpResponse<String> repeat = post("/api/payments/" + auctionId + "/confirm", """
                { "buyerId": "Maya Rivera", "paymentMethod": "Mastercard •••• 8819" }
                """);
        assertThat(repeat.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(repeat.body(), "$.providerReference")).isEqualTo(ref);

        // Audit trail has exactly 3 immutable transitions: PENDING_CHECKOUT -> FAILED -> COMPLETED.
        HttpResponse<String> audit = get("/api/payments/auction/" + auctionId + "/audit");
        assertThat(audit.statusCode()).isEqualTo(200);
        List<String> statuses = JsonPath.read(audit.body(), "$[*].toStatus");
        assertThat(statuses).containsExactly("PENDING_CHECKOUT", "FAILED", "COMPLETED");

        // Fitness function (guardrail 6): UPDATE and DELETE on payment_audit_log are forbidden by DB trigger.
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE payment_audit_log SET detail = 'tampered' WHERE auction_id = ?", auctionId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("strictly append-only");

        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM payment_audit_log WHERE auction_id = ?", auctionId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("strictly append-only");
    }

    @Test
    void marksNotRequiredWhenReserveNotMetAndMapsNotFoundAndValidationErrors() throws Exception {
        UUID auctionId = UUID.randomUUID();
        String eventJson = """
                {
                  "auctionId": "%s",
                  "winnerId": "Maya Rivera",
                  "finalPrice": 120.00,
                  "reservePrice": 250.00,
                  "reserveMet": false,
                  "closedAtUtc": "%s"
                }
                """.formatted(auctionId, Instant.now());

        rabbitTemplate.convertAndSend("auction.events", "auction.closed", eventJson);

        HttpResponse<String> payment = waitForPayment(auctionId);
        assertThat(payment.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(payment.body(), "$.status")).isEqualTo("NOT_REQUIRED");

        HttpResponse<String> attempt = post("/api/payments/" + auctionId + "/confirm", """
                { "buyerId": "Maya Rivera", "paymentMethod": "Visa •••• 4242" }
                """);
        assertThat(attempt.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(attempt.body(), "$.code")).isEqualTo("PAYMENT_NOT_REQUIRED");

        // 404 & 400 checks.
        UUID missingId = UUID.randomUUID();
        assertThat(get("/api/payments/auction/" + missingId).statusCode()).isEqualTo(404);
        assertThat(get("/api/payments/auction/" + missingId + "/audit").statusCode()).isEqualTo(404);
        assertThat(post("/api/payments/" + missingId + "/confirm", """
                { "buyerId": "", "paymentMethod": "" }
                """).statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> waitForPayment(UUID auctionId) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        HttpResponse<String> resp = get("/api/payments/auction/" + auctionId);
        while (resp.statusCode() != 200 && System.currentTimeMillis() < deadline) {
            Thread.sleep(150);
            resp = get("/api/payments/auction/" + auctionId);
        }
        return resp;
    }

    private HttpResponse<String> get(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return HTTP.send(req, HttpResponse.BodyHandlers.ofString());
    }
}
