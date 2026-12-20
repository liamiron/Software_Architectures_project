package com.artauction.bidding.infrastructure.realtime;

import java.io.IOException;
import java.net.URI;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.artauction.bidding.application.BiddingService;
import com.artauction.bidding.domain.Auction;
import com.artauction.bidding.domain.AuctionNotFoundException;
import com.artauction.bidding.domain.AuctionRealtimeUpdate;
import com.artauction.bidding.domain.EventSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Raw WebSocket endpoint ({@code /ws/auctions/{auctionId}}) for live auction viewers.
 *
 * <p>Holds ONLY transient local TCP session handles for this replica; holds zero auction
 * or bid state. All cross-replica fan-out is driven by Redis Pub/Sub.
 */
@Component
class AuctionWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(AuctionWebSocketHandler.class);

    private final ConcurrentHashMap<UUID, Set<WebSocketSession>> sessionsByAuction = new ConcurrentHashMap<>();
    private final BiddingService biddingService;
    private final EventSerializer eventSerializer;

    AuctionWebSocketHandler(BiddingService biddingService, EventSerializer eventSerializer) {
        this.biddingService = biddingService;
        this.eventSerializer = eventSerializer;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        UUID auctionId = extractAuctionId(session.getUri());
        if (auctionId == null) {
            session.close(CloseStatus.BAD_DATA);
            return;
        }
        sessionsByAuction.computeIfAbsent(auctionId, k -> ConcurrentHashMap.newKeySet()).add(session);
        sendInitialSnapshot(session, auctionId);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        UUID auctionId = extractAuctionId(session.getUri());
        if (auctionId == null) {
            return;
        }
        sessionsByAuction.computeIfPresent(auctionId, (id, set) -> {
            set.remove(session);
            return set.isEmpty() ? null : set;
        });
    }

    void fanOut(UUID auctionId, String jsonPayload) {
        Set<WebSocketSession> sessions = sessionsByAuction.get(auctionId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        TextMessage message = new TextMessage(jsonPayload);
        for (WebSocketSession session : sessions) {
            sendSafely(session, message);
        }
    }

    private void sendInitialSnapshot(WebSocketSession session, UUID auctionId) {
        try {
            Auction auction = biddingService.getAuction(auctionId);
            AuctionRealtimeUpdate snapshot = AuctionRealtimeUpdate.snapshot(
                    auction, biddingService.currentServerTimeUtc());
            sendSafely(session, new TextMessage(eventSerializer.toJson(snapshot)));
        } catch (AuctionNotFoundException ignored) {
            // Viewer may connect slightly before auction.created lands; live updates will still arrive.
        }
    }

    private void sendSafely(WebSocketSession session, TextMessage message) {
        synchronized (session) {
            if (!session.isOpen()) {
                return;
            }
            try {
                session.sendMessage(message);
            } catch (IOException ex) {
                log.debug("Closing broken WebSocket session {}: {}", session.getId(), ex.getMessage());
            }
        }
    }

    static UUID extractAuctionId(URI uri) {
        if (uri == null || uri.getPath() == null) {
            return null;
        }
        String path = uri.getPath();
        int lastSlash = path.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash == path.length() - 1) {
            return null;
        }
        try {
            return UUID.fromString(path.substring(lastSlash + 1));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
