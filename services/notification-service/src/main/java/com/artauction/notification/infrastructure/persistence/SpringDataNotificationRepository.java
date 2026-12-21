package com.artauction.notification.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SpringDataNotificationRepository extends JpaRepository<NotificationJpaEntity, UUID> {

    Optional<NotificationJpaEntity> findBySourceEventId(String sourceEventId);

    @Query("""
            SELECT n FROM NotificationJpaEntity n
            WHERE n.recipientId = :userId OR n.recipientId = :broadcastRecipient
            ORDER BY n.createdAtUtc DESC
            """)
    List<NotificationJpaEntity> findRecentForUser(
            @Param("userId") String userId,
            @Param("broadcastRecipient") String broadcastRecipient,
            Pageable pageable);

    long countByRecipientIdAndReadAtUtcIsNull(String recipientId);

    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE NotificationJpaEntity n
            SET n.readAtUtc = :readAtUtc
            WHERE n.recipientId = :userId AND n.readAtUtc IS NULL
            """)
    int markAllReadForUser(@Param("userId") String userId, @Param("readAtUtc") Instant readAtUtc);

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM NotificationJpaEntity n WHERE n.createdAtUtc < :cutoffUtc")
    int deleteOlderThan(@Param("cutoffUtc") Instant cutoffUtc);
}
