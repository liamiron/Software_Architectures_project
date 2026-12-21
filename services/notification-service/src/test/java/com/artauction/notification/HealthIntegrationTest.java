package com.artauction.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

/**
 * Boots the full notification-service against real PostgreSQL + RabbitMQ + Redis containers
 * and checks the health endpoints used by Docker Compose and Kubernetes probes.
 */
class HealthIntegrationTest extends AbstractNotificationIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Autowired
    private Environment environment;

    @Test
    void healthReportsOwnDatabaseBrokerAndRedisUp() throws Exception {
        HttpResponse<String> response = get("/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        String body = response.body();
        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("UP");
        assertThat((String) JsonPath.read(body, "$.components.db.status")).isEqualTo("UP");
        assertThat((String) JsonPath.read(body, "$.components.db.details.database")).isEqualTo("PostgreSQL");
        assertThat((String) JsonPath.read(body, "$.components.rabbit.status")).isEqualTo("UP");
        assertThat((String) JsonPath.read(body, "$.components.redis.status")).isEqualTo("UP");
    }

    @Test
    void readinessProbeDependsOnDatabaseBrokerAndRedis() throws Exception {
        HttpResponse<String> response = get("/actuator/health/readiness");

        assertThat(response.statusCode()).isEqualTo(200);
        Map<String, Object> components = JsonPath.read(response.body(), "$.components");
        assertThat(components).containsKeys("db", "rabbit", "redis", "readinessState");
    }

    @Test
    void livenessProbeIsUp() throws Exception {
        HttpResponse<String> response = get("/actuator/health/liveness");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.status")).isEqualTo("UP");
    }

    private HttpResponse<String> get(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
