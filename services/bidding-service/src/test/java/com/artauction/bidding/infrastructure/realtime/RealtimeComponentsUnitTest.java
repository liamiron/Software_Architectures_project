package com.artauction.bidding.infrastructure.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.application.BiddingService;
import com.artauction.bidding.domain.AuctionNotFoundException;
import com.artauction.bidding.domain.AuctionRealtimeUpdate;
import com.artauction.bidding.domain.AuctionStatus;
import com.artauction.bidding.domain.EventSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

class RealtimeComponentsUnitTest {

    @Test
    void broadcasterSwallowsRedisFailuresGracefully() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        EventSerializer serializer = mock(EventSerializer.class);
        when(serializer.toJson(any())).thenReturn("{}");
        doThrow(new RuntimeException("redis down")).when(redisTemplate).convertAndSend(anyString(), anyString());

        RedisRealTimeBroadcaster broadcaster = new RedisRealTimeBroadcaster(redisTemplate, serializer);
        AuctionRealtimeUpdate update = new AuctionRealtimeUpdate(
                AuctionRealtimeUpdate.TYPE_BID_PLACED, UUID.randomUUID(), new BigDecimal("100.00"),
                "b1", 1, AuctionStatus.OPEN, 1L, Instant.now(), Instant.now());

        broadcaster.broadcast(update);
        verify(redisTemplate).convertAndSend(anyString(), anyString());
    }

    @Test
    void webSocketHandlerHandlesInvalidUrisMissingAuctionsAndBrokenSessions() throws Exception {
        BiddingService biddingService = mock(BiddingService.class);
        EventSerializer serializer = mock(EventSerializer.class);
        AuctionWebSocketHandler handler = new AuctionWebSocketHandler(biddingService, serializer);

        assertThat(AuctionWebSocketHandler.extractAuctionId(null)).isNull();
        assertThat(AuctionWebSocketHandler.extractAuctionId(URI.create("/"))).isNull();
        assertThat(AuctionWebSocketHandler.extractAuctionId(URI.create("/ws/auctions/not-a-uuid"))).isNull();

        WebSocketSession badSession = mock(WebSocketSession.class);
        when(badSession.getUri()).thenReturn(URI.create("/ws/auctions/invalid"));
        handler.afterConnectionEstablished(badSession);
        verify(badSession).close(CloseStatus.BAD_DATA);
        handler.afterConnectionClosed(badSession, CloseStatus.BAD_DATA);

        UUID auctionId = UUID.randomUUID();
        when(biddingService.getAuction(auctionId)).thenThrow(new AuctionNotFoundException(auctionId));

        WebSocketSession openSession = mock(WebSocketSession.class);
        when(openSession.getUri()).thenReturn(URI.create("/ws/auctions/" + auctionId));
        when(openSession.isOpen()).thenReturn(true);
        doThrow(new IOException("broken pipe")).when(openSession).sendMessage(any(TextMessage.class));

        handler.afterConnectionEstablished(openSession);
        handler.fanOut(auctionId, "{\"type\":\"BID_PLACED\"}");
        verify(openSession).sendMessage(any(TextMessage.class));

        // Closed session is skipped cleanly.
        when(openSession.isOpen()).thenReturn(false);
        handler.fanOut(auctionId, "{\"type\":\"BID_PLACED\"}");

        handler.afterConnectionClosed(openSession, CloseStatus.NORMAL);
        handler.fanOut(auctionId, "{\"type\":\"BID_PLACED\"}");
    }

    @Test
    void pubSubListenerIgnoresUnrelatedChannels() {
        AuctionWebSocketHandler handler = mock(AuctionWebSocketHandler.class);
        RedisPubSubListener listener = new RedisPubSubListener(handler);

        DefaultMessage unrelated = new DefaultMessage(
                "other:channel".getBytes(StandardCharsets.UTF_8),
                "{}".getBytes(StandardCharsets.UTF_8));
        listener.onMessage(unrelated, null);

        verify(handler, never()).fanOut(any(), anyString());
    }
}
