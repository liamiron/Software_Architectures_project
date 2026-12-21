package com.artauction.notification.infrastructure.realtime;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Raw WebSocket endpoint ({@code /ws/notifications/{userId}}) for instant user alerts.
 *
 * <p>Holds ONLY transient local TCP session handles for this replica; holds zero notification
 * state. Cross-replica delivery is driven by Redis Pub/Sub.
 */
@Component
class NotificationWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(NotificationWebSocketHandler.class);

    private final ConcurrentHashMap<String, Set<WebSocketSession>> sessionsByUser = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        String userId = extractUserId(session.getUri());
        if (userId == null) {
            session.close(CloseStatus.BAD_DATA);
            return;
        }
        sessionsByUser.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(session);
        sendSafely(session, new TextMessage("{\"eventType\":\"CONNECTED\"}"));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String userId = extractUserId(session.getUri());
        if (userId == null) {
            return;
        }
        sessionsByUser.computeIfPresent(userId, (id, set) -> {
            set.remove(session);
            return set.isEmpty() ? null : set;
        });
    }

    void fanOutToUser(String userId, String jsonPayload) {
        Set<WebSocketSession> sessions = sessionsByUser.get(userId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        TextMessage message = new TextMessage(jsonPayload);
        for (WebSocketSession session : sessions) {
            sendSafely(session, message);
        }
    }

    void fanOutToAll(String jsonPayload) {
        if (sessionsByUser.isEmpty()) {
            return;
        }
        TextMessage message = new TextMessage(jsonPayload);
        for (Set<WebSocketSession> sessions : sessionsByUser.values()) {
            for (WebSocketSession session : sessions) {
                sendSafely(session, message);
            }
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
                log.debug("Closing broken notification WebSocket session {}: {}", session.getId(), ex.getMessage());
            }
        }
    }

    static String extractUserId(URI uri) {
        if (uri == null || uri.getRawPath() == null) {
            return null;
        }
        String rawPath = uri.getRawPath();
        int lastSlash = rawPath.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash == rawPath.length() - 1) {
            return null;
        }
        String decoded = URLDecoder.decode(rawPath.substring(lastSlash + 1), StandardCharsets.UTF_8).trim();
        return decoded.isEmpty() ? null : decoded;
    }
}
