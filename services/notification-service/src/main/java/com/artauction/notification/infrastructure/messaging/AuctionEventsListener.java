package com.artauction.notification.infrastructure.messaging;

import java.nio.charset.StandardCharsets;

import com.artauction.notification.application.NotificationService;
import com.artauction.notification.domain.NotificationEvents;
import com.artauction.notification.domain.NotificationEvents.AuctionClosedPayload;
import com.artauction.notification.domain.NotificationEvents.AuctionEndingSoonPayload;
import com.artauction.notification.domain.NotificationEvents.UserOutbidPayload;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumes asynchronous auction events from RabbitMQ and delegates to {@link NotificationService}.
 * Malformed or unrecognized events are rejected without requeue so RabbitMQ routes them to
 * {@code auction.events.dlx} -> {@code auction.events.dlq}.
 */
@Component
class AuctionEventsListener {

    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    AuctionEventsListener(NotificationService notificationService, ObjectMapper objectMapper) {
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(queues = "${notification.events.queue:notification.auction.events}")
    void onEvent(Message message) {
        String routingKey = message.getMessageProperties().getReceivedRoutingKey();
        String messageId = message.getMessageProperties().getMessageId();
        String jsonPayload = new String(message.getBody(), StandardCharsets.UTF_8);

        if (routingKey == null) {
            throw new AmqpRejectAndDontRequeueException("Missing routing key on notification event");
        }

        try {
            switch (routingKey) {
                case NotificationEvents.BID_OUTBID -> notificationService.handleUserOutbid(
                        messageId, objectMapper.readValue(jsonPayload, UserOutbidPayload.class));
                case NotificationEvents.AUCTION_ENDING_SOON -> notificationService.handleAuctionEndingSoon(
                        messageId, objectMapper.readValue(jsonPayload, AuctionEndingSoonPayload.class));
                case NotificationEvents.AUCTION_CLOSED -> notificationService.handleAuctionClosed(
                        messageId, objectMapper.readValue(jsonPayload, AuctionClosedPayload.class));
                default -> throw new AmqpRejectAndDontRequeueException("Unsupported routing key: " + routingKey);
            }
        } catch (AmqpRejectAndDontRequeueException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AmqpRejectAndDontRequeueException("Failed to process notification event " + routingKey, ex);
        }
    }
}
