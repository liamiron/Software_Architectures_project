package com.artauction.notification.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.artauction.notification.domain.Notification;
import com.artauction.notification.domain.NotificationEvents.AuctionClosedPayload;
import com.artauction.notification.domain.NotificationEvents.AuctionEndingSoonPayload;
import com.artauction.notification.domain.NotificationEvents.UserOutbidPayload;
import com.artauction.notification.domain.NotificationNotFoundException;
import com.artauction.notification.domain.NotificationRealtimeBroadcaster;
import com.artauction.notification.domain.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Core notification use cases. 100% stateless: all notification history lives in
 * {@code notification_db} and all live alerts fan out over Redis Pub/Sub.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final int MAX_FEED_LIMIT = 100;

    private final NotificationRepository repository;
    private final NotificationRealtimeBroadcaster broadcaster;
    private final Clock clock;

    public NotificationService(
            NotificationRepository repository,
            NotificationRealtimeBroadcaster broadcaster,
            Clock clock) {
        this.repository = repository;
        this.broadcaster = broadcaster;
        this.clock = clock;
    }

    @Transactional
    public Optional<Notification> handleUserOutbid(String sourceEventId, UserOutbidPayload event) {
        Objects.requireNonNull(event, "event must not be null");
        if (event.previousBidderId() == null || event.previousBidderId().isBlank()) {
            return Optional.empty();
        }
        String key = resolveEventKey(sourceEventId, "outbid:" + event.auctionId() + ":"
                + event.previousBidderId() + ":" + event.newAmount() + ":" + event.serverTimestampUtc());
        Notification candidate = Notification.userOutbid(
                key, event.previousBidderId(), event.auctionId(), event.newAmount(), clock.instant());
        return persistIdempotentlyAndBroadcast(candidate);
    }

    /**
     * Stores a SINGLE broadcast row ({@code recipientId = ALL}) instead of N per-user rows
     * to avoid write amplification when thousands of collectors watch an auction.
     */
    @Transactional
    public Optional<Notification> handleAuctionEndingSoon(String sourceEventId, AuctionEndingSoonPayload event) {
        Objects.requireNonNull(event, "event must not be null");
        String key = resolveEventKey(sourceEventId, "ending-soon:" + event.auctionId() + ":" + event.endTimeUtc());
        Notification candidate = Notification.auctionEndingSoon(
                key, event.auctionId(), event.currentPrice(), clock.instant());
        return persistIdempotentlyAndBroadcast(candidate);
    }

    @Transactional
    public Optional<Notification> handleAuctionClosed(String sourceEventId, AuctionClosedPayload event) {
        Objects.requireNonNull(event, "event must not be null");
        if (event.winnerId() == null || event.winnerId().isBlank()) {
            return Optional.empty();
        }
        String key = resolveEventKey(sourceEventId, "closed:" + event.auctionId() + ":" + event.winnerId());
        Notification candidate = event.reserveMet()
                ? Notification.auctionClosedWinner(key, event.winnerId(), event.auctionId(), event.finalPrice(), clock.instant())
                : Notification.auctionClosedReserveNotMet(key, event.winnerId(), event.auctionId(), event.finalPrice(), clock.instant());
        return persistIdempotentlyAndBroadcast(candidate);
    }

    @Transactional(readOnly = true)
    public List<Notification> getNotificationsForUser(String userId, int limit) {
        String normalizedUser = requireUserId(userId);
        int boundedLimit = Math.max(1, Math.min(limit, MAX_FEED_LIMIT));
        return repository.findRecentForUser(normalizedUser, boundedLimit);
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(String userId) {
        return repository.countUnreadForUser(requireUserId(userId));
    }

    @Transactional
    public Notification markAsRead(UUID notificationId, String userId) {
        String normalizedUser = requireUserId(userId);
        Notification notification = repository.findById(notificationId)
                .orElseThrow(() -> new NotificationNotFoundException(notificationId));
        if (!notification.isBroadcast() && !notification.getRecipientId().equals(normalizedUser)) {
            throw new NotificationNotFoundException(notificationId);
        }
        if (notification.markRead(clock.instant())) {
            return repository.save(notification);
        }
        return notification;
    }

    @Transactional
    public int markAllAsRead(String userId) {
        return repository.markAllReadForUser(requireUserId(userId), clock.instant());
    }

    /** Retention cleanup for ephemeral operational alerts (e.g., older than 30 days). */
    @Transactional
    public int pruneOlderThan(Duration retention) {
        Objects.requireNonNull(retention, "retention must not be null");
        Instant cutoff = clock.instant().minus(retention);
        return repository.deleteOlderThan(cutoff);
    }

    private Optional<Notification> persistIdempotentlyAndBroadcast(Notification candidate) {
        if (repository.findBySourceEventId(candidate.getSourceEventId()).isPresent()) {
            log.debug("Ignoring duplicate notification event {}", candidate.getSourceEventId());
            return Optional.empty();
        }
        Notification saved;
        try {
            saved = repository.save(candidate);
        } catch (DataIntegrityViolationException duplicate) {
            log.debug("Concurrent duplicate notification event {} ignored", candidate.getSourceEventId());
            return Optional.empty();
        }
        broadcastAfterCommit(saved);
        return Optional.of(saved);
    }

    private void broadcastAfterCommit(Notification saved) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    broadcaster.broadcast(saved);
                }
            });
        } else {
            broadcaster.broadcast(saved);
        }
    }

    private static String resolveEventKey(String sourceEventId, String fallback) {
        if (sourceEventId != null && !sourceEventId.isBlank()) {
            return sourceEventId.trim();
        }
        return fallback;
    }

    private static String requireUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        return userId.trim();
    }
}
