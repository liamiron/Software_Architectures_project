package com.artauction.notification;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point of the notification-service.
 *
 * <p>Milestone 1 skeleton: no business logic yet. The service owns the isolated
 * {@code notification_db} database and talks to other services only through RabbitMQ
 * ({@code auction.events}) or HTTP APIs.
 */
@SpringBootApplication
public class NotificationServiceApplication {

    public static void main(String[] args) {
        // Guardrail: unified global time. The JVM default zone is forced to UTC so no
        // code path can accidentally depend on the host/container local time zone.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(NotificationServiceApplication.class, args);
    }
}
