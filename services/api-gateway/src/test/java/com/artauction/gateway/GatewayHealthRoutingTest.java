package com.artauction.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Verifies the gateway really forwards {@code /health/{service}} to each backend's
 * {@code /actuator/health}, using a real local HTTP server as a stand-in backend.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayHealthRoutingTest {

    private static final List<String> SERVICES = List.of("catalog", "bidding", "notification", "payment");
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final Map<String, String> RECEIVED_PATHS = new ConcurrentHashMap<>();
    private static final HttpServer BACKEND = startFakeBackend();

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        String url = "http://localhost:" + BACKEND.getAddress().getPort();
        SERVICES.forEach(s -> registry.add(s.toUpperCase() + "_SERVICE_URL", () -> url));
    }

    @Autowired
    private Environment environment;

    @AfterAll
    static void stopBackend() {
        BACKEND.stop(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"catalog", "bidding", "notification", "payment"})
    void forwardsServiceHealthToActuatorEndpoint(String service) throws Exception {
        HttpResponse<String> response = get("/health/" + service);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
        assertThat(RECEIVED_PATHS.get("last")).isEqualTo("/actuator/health");
    }

    @Test
    void gatewayOwnHealthIsUp() throws Exception {
        HttpResponse<String> response = get("/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    @Test
    void unknownRoutesAreNotExposed() throws Exception {
        assertThat(get("/health/unknown").statusCode()).isEqualTo(404);
    }

    @Test
    void rejectsMalformedBearerTokensAndForwardsValidTokens() throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest badAuth = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auctions"))
                .header("Authorization", "Bearer bad-format")
                .GET()
                .build();
        assertThat(HTTP.send(badAuth, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);

        HttpRequest goodAuth = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auctions"))
                .header("Authorization", "Bearer muna:Maya Rivera")
                .GET()
                .build();
        assertThat(HTTP.send(goodAuth, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> get(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpServer startFakeBackend() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                RECEIVED_PATHS.put("last", exchange.getRequestURI().getPath());
                byte[] body = "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
