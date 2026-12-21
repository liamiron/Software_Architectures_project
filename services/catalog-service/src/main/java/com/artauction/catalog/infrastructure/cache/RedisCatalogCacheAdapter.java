package com.artauction.catalog.infrastructure.cache;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;

import com.artauction.catalog.domain.CatalogCachePort;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchPage;
import com.artauction.catalog.domain.CatalogSearchModels.AuctionSearchQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Redis read-cache for {@code GET /api/auctions} ({@code < 500ms} browsing target).
 *
 * <p>Uses a monotonic Redis version counter ({@code catalog:cache:version}) so invalidation on
 * {@code auction.created}, {@code bid.placed}, or {@code auction.closed} is a single O(1)
 * {@code INCR} with zero {@code KEYS *} scans.
 */
@Component
class RedisCatalogCacheAdapter implements CatalogCachePort {

    private static final Logger log = LoggerFactory.getLogger(RedisCatalogCacheAdapter.class);
    private static final String VERSION_KEY = "catalog:cache:version";
    private static final String ENTRY_PREFIX = "catalog:search:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    RedisCatalogCacheAdapter(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            @Value("${catalog.cache.ttl-seconds:30}") long ttlSeconds) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.ttl = Duration.ofSeconds(Math.max(1, ttlSeconds));
    }

    @Override
    public Optional<AuctionSearchPage> get(AuctionSearchQuery query) {
        try {
            String key = cacheKey(query);
            String json = redisTemplate.opsForValue().get(key);
            if (json == null) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, AuctionSearchPage.class));
        } catch (RuntimeException ex) {
            log.debug("Catalog cache read bypassed: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void put(AuctionSearchQuery query, AuctionSearchPage page) {
        try {
            String key = cacheKey(query);
            String json = objectMapper.writeValueAsString(page);
            redisTemplate.opsForValue().set(key, json, ttl);
        } catch (RuntimeException ex) {
            log.debug("Catalog cache write skipped: {}", ex.getMessage());
        }
    }

    @Override
    public void evictAll() {
        try {
            redisTemplate.opsForValue().increment(VERSION_KEY);
        } catch (RuntimeException ex) {
            log.debug("Catalog cache eviction skipped: {}", ex.getMessage());
        }
    }

    private String cacheKey(AuctionSearchQuery q) {
        String version = redisTemplate.opsForValue().get(VERSION_KEY);
        if (version == null) {
            version = "0";
        }
        String raw = String.join("|",
                String.valueOf(q.q()),
                String.valueOf(q.style()),
                String.valueOf(q.minPrice()),
                String.valueOf(q.maxPrice()),
                String.valueOf(q.closingBeforeUtc()),
                String.valueOf(q.endingSoon()),
                String.valueOf(q.watchlistUserId()),
                String.valueOf(q.page()),
                String.valueOf(q.size()));
        return ENTRY_PREFIX + "v" + version + ":" + sha256Short(raw);
    }

    private static String sha256Short(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 12);
        } catch (Exception ex) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
