package com.artauction.notification;

import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Real, containerized infrastructure for integration tests (AGENTS.md guardrail 7).
 *
 * <p>The containers are provisioned with the SAME init script and broker definitions
 * that {@code docker-compose.yml} uses, so tests exercise the real per-service roles,
 * databases, vhost and users instead of permissive defaults.
 * Containers are started once per test JVM and reaped by Testcontainers afterwards.
 */
final class InfrastructureContainers {

    static final String SERVICE_KEY = "notification";
    static final Path REPO_ROOT = locateRepoRoot();

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))
            .withCopyFileToContainer(
                    MountableFile.forHostPath(REPO_ROOT.resolve("infra/postgres/init/01-create-service-databases.sh"), 0755),
                    "/docker-entrypoint-initdb.d/01-create-service-databases.sh");

    static final RabbitMQContainer RABBITMQ = new RabbitMQContainer(DockerImageName.parse("rabbitmq:4.1-management"))
            .withCopyFileToContainer(
                    MountableFile.forHostPath(REPO_ROOT.resolve("infra/rabbitmq/rabbitmq.conf")),
                    "/etc/rabbitmq/rabbitmq.conf")
            .withCopyFileToContainer(
                    MountableFile.forHostPath(REPO_ROOT.resolve("infra/rabbitmq/definitions.json")),
                    "/etc/rabbitmq/definitions.json");

    static {
        POSTGRES.start();
        RABBITMQ.start();
    }

    private InfrastructureContainers() {
    }

    /** Points the Spring context at the containers using this service's OWN credentials. */
    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> jdbcUrl(SERVICE_KEY));
        registry.add("spring.datasource.username", () -> SERVICE_KEY + "_user");
        registry.add("spring.datasource.password", () -> SERVICE_KEY + "_pw");
        registry.add("spring.rabbitmq.host", RABBITMQ::getHost);
        registry.add("spring.rabbitmq.port", RABBITMQ::getAmqpPort);
        registry.add("spring.rabbitmq.username", () -> SERVICE_KEY);
        registry.add("spring.rabbitmq.password", () -> SERVICE_KEY + "_pw");
        registry.add("spring.rabbitmq.virtual-host", () -> "auction");
    }

    static String jdbcUrl(String serviceKey) {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + serviceKey + "_db";
    }

    private static Path locateRepoRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve("settings.gradle"))) {
            dir = dir.getParent();
        }
        if (dir == null) {
            throw new IllegalStateException("Could not locate repository root (settings.gradle)");
        }
        return dir;
    }
}
