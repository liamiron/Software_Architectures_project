package com.artauction.bidding.infrastructure.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides a single server-side UTC {@link Clock} bean for all time validations
 * (AGENTS.md guardrail 3). Injectable so tests can control time deterministically.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock utcClock() {
        return Clock.systemUTC();
    }
}
