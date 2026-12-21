package com.artauction.notification.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.notification.domain.Notification;
import com.artauction.notification.domain.NotificationType;

public record NotificationResponse(
        UUID id,
        String recipientId,
        boolean broadcast,
        NotificationType type,
        UUID auctionId,
        String title,
        String message,
        BigDecimal amount,
        Instant createdAtUtc,
        Instant readAtUtc,
        boolean read) {

    static NotificationResponse from(Notification n) {
        return new NotificationResponse(
                n.getId(),
                n.getRecipientId(),
                n.isBroadcast(),
                n.getType(),
                n.getAuctionId(),
                n.getTitle(),
                n.getMessage(),
                n.getAmount(),
                n.getCreatedAtUtc(),
                n.getReadAtUtc(),
                n.isRead());
    }
}
