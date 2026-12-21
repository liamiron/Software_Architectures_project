package com.artauction.notification.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.notification.domain.Notification;
import com.artauction.notification.domain.NotificationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "notifications")
class NotificationJpaEntity {

    @Id
    private UUID id;

    @Column(name = "source_event_id", nullable = false, unique = true, length = 160)
    private String sourceEventId;

    @Column(name = "recipient_id", nullable = false, length = 120)
    private String recipientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 40)
    private NotificationType type;

    @Column(name = "auction_id", nullable = false)
    private UUID auctionId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "message", nullable = false)
    private String message;

    @Column(name = "amount", precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    @Column(name = "read_at_utc")
    private Instant readAtUtc;

    protected NotificationJpaEntity() {
    }

    static NotificationJpaEntity fromDomain(Notification domain) {
        NotificationJpaEntity entity = new NotificationJpaEntity();
        entity.id = domain.getId();
        entity.sourceEventId = domain.getSourceEventId();
        entity.recipientId = domain.getRecipientId();
        entity.type = domain.getType();
        entity.auctionId = domain.getAuctionId();
        entity.title = domain.getTitle();
        entity.message = domain.getMessage();
        entity.amount = domain.getAmount();
        entity.createdAtUtc = domain.getCreatedAtUtc();
        entity.readAtUtc = domain.getReadAtUtc();
        return entity;
    }

    Notification toDomain() {
        return new Notification(
                id,
                sourceEventId,
                recipientId,
                type,
                auctionId,
                title,
                message,
                amount,
                createdAtUtc,
                readAtUtc);
    }
}
