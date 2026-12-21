package com.artauction.notification.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Domain persistence port for notifications (owned exclusively by {@code notification_db}). */
public interface NotificationRepository {

    Notification save(Notification notification);

    Optional<Notification> findById(UUID id);

    Optional<Notification> findBySourceEventId(String sourceEventId);

    List<Notification> findRecentForUser(String userId, int limit);

    long countUnreadForUser(String userId);

    int markAllReadForUser(String userId, Instant readAtUtc);

    int deleteOlderThan(Instant cutoffUtc);
}
