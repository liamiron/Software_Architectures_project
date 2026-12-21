package com.artauction.bidding.infrastructure.messaging;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.application.AuctionManagementService;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Consumes {@code auction.created} from {@code catalog-service} and registers auctions idempotently. */
@Component
class AuctionCreatedListener {

    private final AuctionManagementService managementService;
    private final ObjectMapper objectMapper;

    AuctionCreatedListener(AuctionManagementService managementService, ObjectMapper objectMapper) {
        this.managementService = managementService;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(queues = "${bidding.events.created-queue:bidding.auction.created}")
    void onAuctionCreated(String jsonPayload) {
        try {
            AuctionCreatedPayload event = objectMapper.readValue(jsonPayload, AuctionCreatedPayload.class);
            managementService.registerAuctionIfAbsent(
                    event.auctionId(),
                    event.artistId(),
                    event.startingPrice(),
                    event.reservePrice(),
                    event.startTimeUtc(),
                    event.endTimeUtc());
        } catch (RuntimeException ex) {
            throw new AmqpRejectAndDontRequeueException("Failed to process auction.created event", ex);
        }
    }

    record AuctionCreatedPayload(
            UUID auctionId,
            String artistId,
            BigDecimal startingPrice,
            BigDecimal reservePrice,
            Instant startTimeUtc,
            Instant endTimeUtc) {}
}
