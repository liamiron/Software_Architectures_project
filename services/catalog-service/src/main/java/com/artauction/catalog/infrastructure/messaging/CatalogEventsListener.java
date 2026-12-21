package com.artauction.catalog.infrastructure.messaging;

import java.nio.charset.StandardCharsets;

import com.artauction.catalog.application.CatalogService;
import com.artauction.catalog.domain.CatalogEvents;
import com.artauction.catalog.domain.CatalogEvents.AuctionClosedPayload;
import com.artauction.catalog.domain.CatalogEvents.BidPlacedPayload;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Consumes {@code bid.placed} and {@code auction.closed} to keep catalog read models & Redis cache fresh. */
@Component
class CatalogEventsListener {

    private final CatalogService catalogService;
    private final ObjectMapper objectMapper;

    CatalogEventsListener(CatalogService catalogService, ObjectMapper objectMapper) {
        this.catalogService = catalogService;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(queues = "${catalog.events.queue:catalog.auction.events}")
    void onEvent(Message message) {
        String routingKey = message.getMessageProperties().getReceivedRoutingKey();
        String json = new String(message.getBody(), StandardCharsets.UTF_8);
        if (routingKey == null) {
            throw new AmqpRejectAndDontRequeueException("Missing routing key on catalog event");
        }
        try {
            switch (routingKey) {
                case CatalogEvents.BID_PLACED -> catalogService.handleBidPlaced(
                        objectMapper.readValue(json, BidPlacedPayload.class));
                case CatalogEvents.AUCTION_CLOSED -> catalogService.handleAuctionClosed(
                        objectMapper.readValue(json, AuctionClosedPayload.class));
                default -> throw new AmqpRejectAndDontRequeueException("Unsupported routing key: " + routingKey);
            }
        } catch (AmqpRejectAndDontRequeueException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AmqpRejectAndDontRequeueException("Failed to process catalog event " + routingKey, ex);
        }
    }
}
