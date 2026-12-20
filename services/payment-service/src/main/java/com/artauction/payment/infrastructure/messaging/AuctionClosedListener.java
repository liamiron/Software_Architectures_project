package com.artauction.payment.infrastructure.messaging;

import com.artauction.payment.application.PaymentService;
import com.artauction.payment.domain.AuctionClosedPayload;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Consumes {@code auction.closed} events from RabbitMQ and triggers idempotent payment initiation. */
@Component
class AuctionClosedListener {

    private final PaymentService paymentService;
    private final ObjectMapper objectMapper;

    AuctionClosedListener(PaymentService paymentService, ObjectMapper objectMapper) {
        this.paymentService = paymentService;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(queues = "${payment.events.queue:payment.auction.closed}")
    void onAuctionClosed(String jsonPayload) {
        AuctionClosedPayload event = objectMapper.readValue(jsonPayload, AuctionClosedPayload.class);
        paymentService.handleAuctionClosed(event);
    }
}
