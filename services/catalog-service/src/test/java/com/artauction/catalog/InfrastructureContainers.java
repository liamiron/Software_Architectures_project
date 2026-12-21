package com.artauction.catalog;

import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Real, containerized infrastructure for catalog-service integration tests:
 * PostgreSQL 17, RabbitMQ 4.1, Redis 7.2, and MinIO (pinned tag).
 */
final class InfrastructureContainers {

    static final String SERVICE_KEY = "catalog";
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

    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.2-alpine"))
            .withExposedPorts(6379);

    @SuppressWarnings("resource")
    static final GenericContainer<?> MINIO = new GenericContainer<>(
            DockerImageName.parse("chrislusf/seaweedfs:3.85"))
            .withCommand("server", "-s3", "-s3.port=9000", "-dir=/data", "-master.volumeSizeLimitMB=128")
            .withExposedPorts(9000)
            .waitingFor(Wait.forListeningPort());

    static {
        POSTGRES.start();
        RABBITMQ.start();
        REDIS.start();
        MINIO.start();
    }

    private InfrastructureContainers() {}

    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> jdbcUrl(SERVICE_KEY));
        registry.add("spring.datasource.username", () -> SERVICE_KEY + "_user");
        registry.add("spring.datasource.password", () -> SERVICE_KEY + "_pw");
        registry.add("spring.rabbitmq.host", RABBITMQ::getHost);
        registry.add("spring.rabbitmq.port", RABBITMQ::getAmqpPort);
        registry.add("spring.rabbitmq.username", () -> SERVICE_KEY);
        registry.add("spring.rabbitmq.password", () -> SERVICE_KEY + "_pw");
        registry.add("spring.rabbitmq.virtual-host", () -> "auction");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("catalog.storage.endpoint", () -> "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000));
        registry.add("catalog.storage.access-key", () -> "minioadmin");
        registry.add("catalog.storage.secret-key", () -> "minioadmin");
        registry.add("catalog.seed.enabled", () -> "false");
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
