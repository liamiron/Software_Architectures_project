package com.artauction.notification.api;

import java.util.List;
import java.util.UUID;

import com.artauction.notification.application.NotificationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST API for reading notification history and updating read state. */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public NotificationFeedResponse listNotifications(
            @RequestParam("userId") String userId,
            @RequestParam(name = "limit", defaultValue = "30") int limit) {
        List<NotificationResponse> items = notificationService.getNotificationsForUser(userId, limit)
                .stream()
                .map(NotificationResponse::from)
                .toList();
        long unreadCount = notificationService.getUnreadCount(userId);
        return new NotificationFeedResponse(items, unreadCount);
    }

    @PostMapping("/{notificationId}/read")
    public NotificationResponse markAsRead(
            @PathVariable("notificationId") UUID notificationId,
            @RequestParam("userId") String userId) {
        return NotificationResponse.from(notificationService.markAsRead(notificationId, userId));
    }

    @PostMapping("/read-all")
    public MarkAllReadResponse markAllAsRead(@RequestParam("userId") String userId) {
        int updated = notificationService.markAllAsRead(userId);
        return new MarkAllReadResponse(updated);
    }
}
