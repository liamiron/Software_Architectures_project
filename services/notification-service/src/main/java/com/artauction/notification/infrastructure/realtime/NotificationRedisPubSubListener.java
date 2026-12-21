package com.artauction.notification.infrastructure.realtime;

import java.nio.charset.StandardCharsets;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

/**
 * Subscribes to Redis {@code notification:user:*} and {@code notification:broadcast}
 * channels and forwards incoming alerts to local WebSocket sessions.
 */
@Component
class NotificationRedisPubSubListener implements MessageListener {

    private final NotificationWebSocketHandler webSocketHandler;

    NotificationRedisPubSubListener(NotificationWebSocketHandler webSocketHandler) {
        this.webSocketHandler = webSocketHandler;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        String payload = new String(message.getBody(), StandardCharsets.UTF_8);

        if (RedisNotificationBroadcaster.BROADCAST_CHANNEL.equals(channel)) {
            webSocketHandler.fanOutToAll(payload);
            return;
        }
        if (channel.startsWith(RedisNotificationBroadcaster.USER_CHANNEL_PREFIX)) {
            String userId = channel.substring(RedisNotificationBroadcaster.USER_CHANNEL_PREFIX.length());
            webSocketHandler.fanOutToUser(userId, payload);
        }
    }
}
