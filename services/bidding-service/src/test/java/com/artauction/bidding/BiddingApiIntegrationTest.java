package com.artauction.bidding;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** End-to-end HTTP + PostgreSQL integration tests for bidding-service Milestone 2 APIs. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BiddingApiIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        InfrastructureContainers.register(registry);
    }

    @Autowired
    private Environment environment;

    @Test
    void fullBiddingLifecyclePersistsAndReturnsChronologicalHistory() throws Exception {
        UUID auctionId = UUID.randomUUID();
        Instant start = Instant.now().minusSeconds(60);
        Instant end = Instant.now().plusSeconds(300);

        HttpResponse<String> seeded = post("/api/internal/auctions", """
                {
                  "auctionId": "%s",
                  "artistId": "artist-monet",
                  "startingPrice": 100.00,
                  "reservePrice": 250.00,
                  "startTimeUtc": "%s",
                  "endTimeUtc": "%s"
                }
                """.formatted(auctionId, start, end));
        assertThat(seeded.statusCode()).isEqualTo(201);
        assertThat((String) JsonPath.read(seeded.body(), "$.auctionId")).isEqualTo(auctionId.toString());
        assertThat(((Number) JsonPath.read(seeded.body(), "$.currentPrice")).doubleValue()).isEqualTo(100.0);

        // Duplicate seed is rejected with 409 Conflict.
        HttpResponse<String> duplicate = post("/api/internal/auctions", """
                {
                  "auctionId": "%s",
                  "artistId": "artist-monet",
                  "startingPrice": 100.00,
                  "reservePrice": 250.00,
                  "startTimeUtc": "%s",
                  "endTimeUtc": "%s"
                }
                """.formatted(auctionId, start, end));
        assertThat(duplicate.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(duplicate.body(), "$.code")).isEqualTo("AUCTION_ALREADY_EXISTS");

        // Place first bid.
        HttpResponse<String> bid1 = post("/api/auctions/" + auctionId + "/bids", """
                { "bidderId": "collector-1", "amount": 150.00 }
                """);
        assertThat(bid1.statusCode()).isEqualTo(201);
        assertThat(((Number) JsonPath.read(bid1.body(), "$.sequenceNumber")).longValue()).isEqualTo(1L);
        assertThat((Object) JsonPath.read(bid1.body(), "$.previousBidderId")).isNull();

        // Place second bid outbidding collector-1.
        HttpResponse<String> bid2 = post("/api/auctions/" + auctionId + "/bids", """
                { "bidderId": "collector-2", "amount": 200.50 }
                """);
        assertThat(bid2.statusCode()).isEqualTo(201);
        assertThat(((Number) JsonPath.read(bid2.body(), "$.sequenceNumber")).longValue()).isEqualTo(2L);
        assertThat((String) JsonPath.read(bid2.body(), "$.previousBidderId")).isEqualTo("collector-1");

        // GET auction state reflects latest highest bid.
        HttpResponse<String> state = get("/api/auctions/" + auctionId);
        assertThat(state.statusCode()).isEqualTo(200);
        assertThat(((Number) JsonPath.read(state.body(), "$.currentPrice")).doubleValue()).isEqualTo(200.5);
        assertThat((String) JsonPath.read(state.body(), "$.highestBidderId")).isEqualTo("collector-2");
        assertThat(((Number) JsonPath.read(state.body(), "$.bidCount")).intValue()).isEqualTo(2);

        // GET bid history returns strictly ascending sequence numbers.
        HttpResponse<String> history = get("/api/auctions/" + auctionId + "/bids");
        assertThat(history.statusCode()).isEqualTo(200);
        List<Integer> sequences = JsonPath.read(history.body(), "$[*].sequenceNumber");
        assertThat(sequences).containsExactly(1, 2);
    }

    @Test
    void seedsWithGeneratedIdWhenAuctionIdOmitted() throws Exception {
        Instant start = Instant.now().minusSeconds(10);
        Instant end = Instant.now().plusSeconds(60);

        HttpResponse<String> seeded = post("/api/internal/auctions", """
                {
                  "artistId": "artist-kahlo",
                  "startingPrice": 50.00,
                  "reservePrice": 50.00,
                  "startTimeUtc": "%s",
                  "endTimeUtc": "%s"
                }
                """.formatted(start, end));
        assertThat(seeded.statusCode()).isEqualTo(201);
        assertThat(UUID.fromString(JsonPath.read(seeded.body(), "$.auctionId"))).isNotNull();
    }

    @Test
    void mapsDomainAndValidationErrorsToExpectedHttpStatuses() throws Exception {
        UUID missingId = UUID.randomUUID();
        assertThat(get("/api/auctions/" + missingId).statusCode()).isEqualTo(404);
        assertThat(get("/api/auctions/" + missingId + "/bids").statusCode()).isEqualTo(404);
        assertThat(post("/api/auctions/" + missingId + "/bids", """
                { "bidderId": "collector-1", "amount": 50.00 }
                """).statusCode()).isEqualTo(404);

        UUID auctionId = UUID.randomUUID();
        Instant start = Instant.now().minusSeconds(60);
        Instant end = Instant.now().plusSeconds(300);
        post("/api/internal/auctions", """
                {
                  "auctionId": "%s",
                  "artistId": "artist-owner",
                  "startingPrice": 100.00,
                  "reservePrice": 100.00,
                  "startTimeUtc": "%s",
                  "endTimeUtc": "%s"
                }
                """.formatted(auctionId, start, end));

        // Bean validation failure -> 400.
        HttpResponse<String> invalidPayload = post("/api/auctions/" + auctionId + "/bids", """
                { "bidderId": "", "amount": -5 }
                """);
        assertThat(invalidPayload.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(invalidPayload.body(), "$.code")).isEqualTo("VALIDATION_ERROR");

        // Artist bidding on own auction -> 400 INVALID_BID.
        HttpResponse<String> selfBid = post("/api/auctions/" + auctionId + "/bids", """
                { "bidderId": "artist-owner", "amount": 150.00 }
                """);
        assertThat(selfBid.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(selfBid.body(), "$.code")).isEqualTo("INVALID_BID");

        // Bid too low -> 409 BID_TOO_LOW.
        HttpResponse<String> lowBid = post("/api/auctions/" + auctionId + "/bids", """
                { "bidderId": "collector-1", "amount": 100.00 }
                """);
        assertThat(lowBid.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(lowBid.body(), "$.code")).isEqualTo("BID_TOO_LOW");

        // Expired auction -> 409 AUCTION_EXPIRED.
        UUID expiredId = UUID.randomUUID();
        post("/api/internal/auctions", """
                {
                  "auctionId": "%s",
                  "artistId": "artist-owner",
                  "startingPrice": 100.00,
                  "reservePrice": 100.00,
                  "startTimeUtc": "%s",
                  "endTimeUtc": "%s"
                }
                """.formatted(expiredId, Instant.now().minusSeconds(120), Instant.now().minusSeconds(10)));

        HttpResponse<String> expiredBid = post("/api/auctions/" + expiredId + "/bids", """
                { "bidderId": "collector-1", "amount": 200.00 }
                """);
        assertThat(expiredBid.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(expiredBid.body(), "$.code")).isEqualTo("AUCTION_EXPIRED");
    }

    private HttpResponse<String> get(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
