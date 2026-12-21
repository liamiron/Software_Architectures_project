package com.artauction.notification.domain;

/** Stateless real-time push port (implemented via Redis Pub/Sub -> WebSocket fan-out). */
public interface NotificationRealtimeBroadcaster {

    void broadcast(Notification notification);
}
