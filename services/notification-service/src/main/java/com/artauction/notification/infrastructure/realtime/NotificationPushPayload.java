package com.artauction.notification.infrastructure.realtime;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.notification.domain.Notification;
import com.artauction.notification.domain.NotificationType;

/** JSON envelope pushed over Redis Pub/Sub and WebSocket to connected collectors. */
record NotificationPushPayload(
        String eventType,
        UUID id,
        String recipientId,
        boolean broadcast,
        NotificationType type,
        UUID auctionId,
        String title,
        String message,
        BigDecimal amount,
        Instant createdAtUtc,
        boolean read) {

    static NotificationPushPayload created(Notification notification) {
        return new NotificationPushPayload(
                "NOTIFICATION_CREATED",
                notification.getId(),
                notification.getRecipientId(),
                notification.isBroadcast(),
                notification.getType(),
                notification.getAuctionId(),
                notification.getTitle(),
                notification.getMessage(),
                notification.getAmount(),
                notification.getCreatedAtUtc(),
                notification.isRead());
    }
}
