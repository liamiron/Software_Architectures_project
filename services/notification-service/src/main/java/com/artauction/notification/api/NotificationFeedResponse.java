package com.artauction.notification.api;

import java.util.List;

public record NotificationFeedResponse(
        List<NotificationResponse> notifications,
        long unreadCount) {
}
