package com.artauction.bidding.infrastructure.realtime;

import com.artauction.bidding.domain.AuctionRealtimeUpdate;
import com.artauction.bidding.domain.EventSerializer;
import com.artauction.bidding.domain.RealTimeBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Publishes real-time auction updates to Redis Pub/Sub ({@code bidding:auction:<id>})
 * so every stateless bidding-service replica fans the update out to its connected viewers.
 */
@Component
class RedisRealTimeBroadcaster implements RealTimeBroadcaster {

    static final String CHANNEL_PREFIX = "bidding:auction:";

    private static final Logger log = LoggerFactory.getLogger(RedisRealTimeBroadcaster.class);

    private final StringRedisTemplate redisTemplate;
    private final EventSerializer eventSerializer;

    RedisRealTimeBroadcaster(StringRedisTemplate redisTemplate, EventSerializer eventSerializer) {
        this.redisTemplate = redisTemplate;
        this.eventSerializer = eventSerializer;
    }

    @Override
    public void broadcast(AuctionRealtimeUpdate update) {
        String channel = CHANNEL_PREFIX + update.auctionId();
        String payload = eventSerializer.toJson(update);
        try {
            redisTemplate.convertAndSend(channel, payload);
        } catch (RuntimeException ex) {
            // Fire-and-forget by design (ADR-003): PostgreSQL & RabbitMQ remain the source of truth.
            log.warn("Failed to broadcast real-time update to {}: {}", channel, ex.getMessage());
        }
    }
}
