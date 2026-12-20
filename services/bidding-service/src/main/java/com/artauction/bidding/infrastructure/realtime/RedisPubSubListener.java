package com.artauction.bidding.infrastructure.realtime;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

/** Subscribes to Redis {@code bidding:auction:*} and forwards updates to local WebSocket viewers. */
@Component
class RedisPubSubListener implements MessageListener {

    private final AuctionWebSocketHandler webSocketHandler;

    RedisPubSubListener(AuctionWebSocketHandler webSocketHandler) {
        this.webSocketHandler = webSocketHandler;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        if (!channel.startsWith(RedisRealTimeBroadcaster.CHANNEL_PREFIX)) {
            return;
        }
        UUID auctionId = UUID.fromString(channel.substring(RedisRealTimeBroadcaster.CHANNEL_PREFIX.length()));
        String payload = new String(message.getBody(), StandardCharsets.UTF_8);
        webSocketHandler.fanOut(auctionId, payload);
    }
}
