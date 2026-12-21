package com.artauction.gateway;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Lightweight token authentication filter at the gateway edge.
 *
 * <p>Validates {@code Authorization: Bearer muna:<userId>} tokens, rejects malformed Bearer
 * credentials with {@code 401 Unauthorized}, and forwards {@code X-Authenticated-User} to
 * downstream domain services.
 */
@Component
class GatewayTokenAuthFilter implements GlobalFilter, Ordered {

    private final String tokenPrefix;
    private final boolean requireWrites;

    GatewayTokenAuthFilter(
            @Value("${gateway.auth.token-prefix:muna:}") String tokenPrefix,
            @Value("${gateway.auth.require-writes:false}") boolean requireWrites) {
        this.tokenPrefix = tokenPrefix;
        this.requireWrites = requireWrites;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        if (!path.startsWith("/api/")) {
            return chain.filter(exchange);
        }

        String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader != null && !authHeader.isBlank()) {
            String userId = extractValidUser(authHeader);
            if (userId == null) {
                return unauthorized(exchange, "Invalid Bearer token format (expected: Bearer " + tokenPrefix + "<userId>)");
            }
            ServerHttpRequest mutated = exchange.getRequest().mutate()
                    .header("X-Authenticated-User", userId)
                    .build();
            return chain.filter(exchange.mutate().request(mutated).build());
        }

        HttpMethod method = exchange.getRequest().getMethod();
        boolean isWrite = method == HttpMethod.POST || method == HttpMethod.PUT || method == HttpMethod.DELETE;
        if (requireWrites && isWrite) {
            return unauthorized(exchange, "Authentication required for write operations");
        }
        return chain.filter(exchange);
    }

    private String extractValidUser(String authHeader) {
        if (!authHeader.startsWith("Bearer ")) {
            return null;
        }
        String token = authHeader.substring("Bearer ".length()).trim();
        if (!token.startsWith(tokenPrefix)) {
            return null;
        }
        String userId = token.substring(tokenPrefix.length()).trim();
        return userId.isEmpty() ? null : userId;
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = ("{\"error\":\"UNAUTHORIZED\",\"message\":\"" + message + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
