package com.artauction.notification.infrastructure.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Provides a single UTC {@link Clock} bean for all server-side timestamps. */
@Configuration
class ClockConfig {

    @Bean
    Clock utcClock() {
        return Clock.systemUTC();
    }
}
