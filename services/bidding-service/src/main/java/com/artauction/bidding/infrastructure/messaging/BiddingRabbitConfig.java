package com.artauction.bidding.infrastructure.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares bidding-service's durable quorum queue for {@code auction.created} events
 * emitted by {@code catalog-service}.
 */
@Configuration
class BiddingRabbitConfig {

    @Bean
    Queue auctionCreatedQueue(
            @Value("${bidding.events.created-queue:bidding.auction.created}") String queueName,
            @Value("${bidding.events.dlx:auction.events.dlx}") String dlx) {
        return QueueBuilder.durable(queueName)
                .quorum()
                .deadLetterExchange(dlx)
                .build();
    }

    @Bean
    Binding auctionCreatedBinding(
            @Value("${bidding.events.created-queue:bidding.auction.created}") String queueName,
            @Value("${bidding.events.exchange:auction.events}") String exchange) {
        return new Binding(queueName, Binding.DestinationType.QUEUE, exchange, "auction.created", null);
    }
}
