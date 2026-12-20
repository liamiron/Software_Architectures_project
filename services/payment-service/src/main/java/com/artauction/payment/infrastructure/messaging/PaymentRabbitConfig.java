package com.artauction.payment.infrastructure.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares payment-service's durable quorum queue and binds it to the pre-provisioned
 * {@code auction.events} exchange (owned declaratively by RabbitMQ {@code definitions.json}).
 */
@Configuration
class PaymentRabbitConfig {

    @Bean
    Queue auctionClosedQueue(
            @Value("${payment.events.queue:payment.auction.closed}") String queueName,
            @Value("${payment.events.dlx:auction.events.dlx}") String dlx) {
        return QueueBuilder.durable(queueName)
                .quorum()
                .deadLetterExchange(dlx)
                .build();
    }

    @Bean
    Binding auctionClosedBinding(
            @Value("${payment.events.queue:payment.auction.closed}") String queueName,
            @Value("${payment.events.exchange:auction.events}") String exchange,
            @Value("${payment.events.routing-key:auction.closed}") String routingKey) {
        return new Binding(queueName, Binding.DestinationType.QUEUE, exchange, routingKey, null);
    }
}
