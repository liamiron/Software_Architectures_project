package com.artauction.gateway;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Stateless Redis-backed per-client rate limiter on {@code /api/**}.
 * Uses atomic {@code INCR} + 60s expiry per minute bucket so multiple gateway replicas share limits.
 */
@Component
class GatewayRedisRateLimitFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(GatewayRedisRateLimitFilter.class);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final boolean enabled;
    private final long requestsPerMinute;

    GatewayRedisRateLimitFilter(
            ReactiveStringRedisTemplate redisTemplate,
            @Value("${gateway.rate-limit.enabled:true}") boolean enabled,
            @Value("${gateway.rate-limit.requests-per-minute:600}") long requestsPerMinute) {
        this.redisTemplate = redisTemplate;
        this.enabled = enabled;
        this.requestsPerMinute = Math.max(1, requestsPerMinute);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!enabled || !exchange.getRequest().getURI().getPath().startsWith("/api/")) {
            return chain.filter(exchange);
        }

        String clientKey = resolveClientKey(exchange);
        long minuteBucket = Instant.now().getEpochSecond() / 60;
        String redisKey = "gateway:ratelimit:" + clientKey + ":" + minuteBucket;

        return redisTemplate.opsForValue().increment(redisKey)
                .flatMap(count -> {
                    Mono<Boolean> expire = (count != null && count == 1L)
                            ? redisTemplate.expire(redisKey, Duration.ofSeconds(65))
                            : Mono.just(true);
                    return expire.thenReturn(count != null ? count : 1L);
                })
                .flatMap(count -> {
                    long remaining = Math.max(0, requestsPerMinute - count);
                    exchange.getResponse().getHeaders().set("X-RateLimit-Limit", String.valueOf(requestsPerMinute));
                    exchange.getResponse().getHeaders().set("X-RateLimit-Remaining", String.valueOf(remaining));
                    if (count > requestsPerMinute) {
                        var response = exchange.getResponse();
                        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                        byte[] body = "{\"error\":\"RATE_LIMITED\",\"message\":\"Too many requests — please slow down.\"}"
                                .getBytes(StandardCharsets.UTF_8);
                        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
                    }
                    return chain.filter(exchange);
                })
                .onErrorResume(ex -> {
                    log.debug("Rate limiter bypassed (Redis unavailable): {}", ex.getMessage());
                    return chain.filter(exchange);
                });
    }

    private String resolveClientKey(ServerWebExchange exchange) {
        String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        var remote = exchange.getRequest().getRemoteAddress();
        return remote != null && remote.getAddress() != null ? remote.getAddress().getHostAddress() : "local";
    }

    @Override
    public int getOrder() {
        return -50;
    }
}
