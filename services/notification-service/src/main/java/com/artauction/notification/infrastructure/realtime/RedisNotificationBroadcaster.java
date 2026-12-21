package com.artauction.notification.infrastructure.realtime;

import com.artauction.notification.domain.Notification;
import com.artauction.notification.domain.NotificationRealtimeBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Publishes real-time notifications to Redis Pub/Sub so every stateless replica of
 * {@code notification-service} pushes alerts to its connected WebSocket clients in {@code < 1s}.
 */
@Component
class RedisNotificationBroadcaster implements NotificationRealtimeBroadcaster {

    static final String USER_CHANNEL_PREFIX = "notification:user:";
    static final String BROADCAST_CHANNEL = "notification:broadcast";

    private static final Logger log = LoggerFactory.getLogger(RedisNotificationBroadcaster.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    RedisNotificationBroadcaster(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void broadcast(Notification notification) {
        String channel = notification.isBroadcast()
                ? BROADCAST_CHANNEL
                : USER_CHANNEL_PREFIX + notification.getRecipientId();
        try {
            String json = objectMapper.writeValueAsString(NotificationPushPayload.created(notification));
            redisTemplate.convertAndSend(channel, json);
        } catch (RuntimeException ex) {
            // Fire-and-forget by design: notification_db remains the durable source of truth.
            log.warn("Failed to publish real-time notification to {}: {}", channel, ex.getMessage());
        }
    }
}
