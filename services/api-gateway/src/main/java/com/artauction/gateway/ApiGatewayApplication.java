package com.artauction.gateway;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Single entry point of the platform (HTTP now, WebSockets from Milestone 8).
 *
 * <p>Milestone 1 skeleton: only exposes the health of every backend service under
 * {@code /health/{service}}. The gateway is stateless and owns no data store.
 */
@SpringBootApplication
public class ApiGatewayApplication {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
