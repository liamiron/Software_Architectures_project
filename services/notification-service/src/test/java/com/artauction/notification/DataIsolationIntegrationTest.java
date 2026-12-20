package com.artauction.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Fitness function for AGENTS.md guardrail 1 (strict data isolation):
 * the notification-service role can reach its own database but is REJECTED by PostgreSQL
 * when it tries to connect to any database owned by another service.
 */
class DataIsolationIntegrationTest {

    private static final String OWN = InfrastructureContainers.SERVICE_KEY;
    private static final List<String> ALL_SERVICES = List.of("catalog", "bidding", "notification", "payment");
    private static final String INSUFFICIENT_PRIVILEGE = "42501";

    @Test
    void canConnectToOwnDatabase() throws SQLException {
        try (Connection connection = connectAsOwnRole(OWN);
             ResultSet rs = connection.createStatement().executeQuery("SELECT current_database(), current_user")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo(OWN + "_db");
            assertThat(rs.getString(2)).isEqualTo(OWN + "_user");
        }
    }

    @Test
    void cannotConnectToAnyOtherServiceDatabase() {
        ALL_SERVICES.stream()
                .filter(other -> !other.equals(OWN))
                .forEach(other -> assertThatThrownBy(() -> connectAsOwnRole(other).close())
                        .as("%s_user must not connect to %s_db", OWN, other)
                        .isInstanceOf(SQLException.class)
                        .extracting(e -> ((SQLException) e).getSQLState())
                        .isEqualTo(INSUFFICIENT_PRIVILEGE));
    }

    private static Connection connectAsOwnRole(String targetService) throws SQLException {
        return DriverManager.getConnection(InfrastructureContainers.jdbcUrl(targetService), OWN + "_user", OWN + "_pw");
    }
}
