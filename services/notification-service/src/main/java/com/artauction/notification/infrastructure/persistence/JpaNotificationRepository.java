package com.artauction.notification.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.artauction.notification.domain.Notification;
import com.artauction.notification.domain.NotificationRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

@Repository
class JpaNotificationRepository implements NotificationRepository {

    private final SpringDataNotificationRepository springData;

    JpaNotificationRepository(SpringDataNotificationRepository springData) {
        this.springData = springData;
    }

    @Override
    public Notification save(Notification notification) {
        return springData.saveAndFlush(NotificationJpaEntity.fromDomain(notification)).toDomain();
    }

    @Override
    public Optional<Notification> findById(UUID id) {
        return springData.findById(id).map(NotificationJpaEntity::toDomain);
    }

    @Override
    public Optional<Notification> findBySourceEventId(String sourceEventId) {
        return springData.findBySourceEventId(sourceEventId).map(NotificationJpaEntity::toDomain);
    }

    @Override
    public List<Notification> findRecentForUser(String userId, int limit) {
        return springData.findRecentForUser(userId, Notification.BROADCAST_RECIPIENT, PageRequest.of(0, limit))
                .stream()
                .map(NotificationJpaEntity::toDomain)
                .toList();
    }

    @Override
    public long countUnreadForUser(String userId) {
        return springData.countByRecipientIdAndReadAtUtcIsNull(userId);
    }

    @Override
    public int markAllReadForUser(String userId, Instant readAtUtc) {
        return springData.markAllReadForUser(userId, readAtUtc);
    }

    @Override
    public int deleteOlderThan(Instant cutoffUtc) {
        return springData.deleteOlderThan(cutoffUtc);
    }
}
