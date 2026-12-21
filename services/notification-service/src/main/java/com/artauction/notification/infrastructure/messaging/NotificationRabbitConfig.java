package com.artauction.notification.infrastructure.messaging;

import com.artauction.notification.domain.NotificationEvents;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares notification-service's durable quorum queue and binds it to the pre-provisioned
 * {@code auction.events} topic exchange for {@code bid.outbid}, {@code auction.ending_soon},
 * and {@code auction.closed}.
 */
@Configuration
class NotificationRabbitConfig {

    @Bean
    Queue notificationEventsQueue(
            @Value("${notification.events.queue:notification.auction.events}") String queueName,
            @Value("${notification.events.dlx:auction.events.dlx}") String dlx) {
        return QueueBuilder.durable(queueName)
                .quorum()
                .deadLetterExchange(dlx)
                .build();
    }

    @Bean
    Binding outbidBinding(
            @Value("${notification.events.queue:notification.auction.events}") String queueName,
            @Value("${notification.events.exchange:auction.events}") String exchange) {
        return new Binding(queueName, Binding.DestinationType.QUEUE, exchange, NotificationEvents.BID_OUTBID, null);
    }

    @Bean
    Binding endingSoonBinding(
            @Value("${notification.events.queue:notification.auction.events}") String queueName,
            @Value("${notification.events.exchange:auction.events}") String exchange) {
        return new Binding(queueName, Binding.DestinationType.QUEUE, exchange, NotificationEvents.AUCTION_ENDING_SOON, null);
    }

    @Bean
    Binding auctionClosedBinding(
            @Value("${notification.events.queue:notification.auction.events}") String queueName,
            @Value("${notification.events.exchange:auction.events}") String exchange) {
        return new Binding(queueName, Binding.DestinationType.QUEUE, exchange, NotificationEvents.AUCTION_CLOSED, null);
    }
}
