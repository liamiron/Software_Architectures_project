package com.artauction.catalog.infrastructure.messaging;

import com.artauction.catalog.domain.CatalogEvents;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares catalog-service's durable quorum queue and binds it to the pre-provisioned
 * {@code auction.events} exchange for {@code bid.placed} and {@code auction.closed}.
 */
@Configuration
class CatalogRabbitConfig {

    @Bean
    Queue catalogEventsQueue(
            @Value("${catalog.events.queue:catalog.auction.events}") String queueName,
            @Value("${catalog.events.dlx:auction.events.dlx}") String dlx) {
        return QueueBuilder.durable(queueName)
                .quorum()
                .deadLetterExchange(dlx)
                .build();
    }

    @Bean
    Binding bidPlacedBinding(
            @Value("${catalog.events.queue:catalog.auction.events}") String queueName,
            @Value("${catalog.events.exchange:auction.events}") String exchange) {
        return new Binding(queueName, Binding.DestinationType.QUEUE, exchange, CatalogEvents.BID_PLACED, null);
    }

    @Bean
    Binding auctionClosedBinding(
            @Value("${catalog.events.queue:catalog.auction.events}") String queueName,
            @Value("${catalog.events.exchange:auction.events}") String exchange) {
        return new Binding(queueName, Binding.DestinationType.QUEUE, exchange, CatalogEvents.AUCTION_CLOSED, null);
    }
}
