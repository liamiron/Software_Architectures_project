package com.artauction.bidding.infrastructure.messaging;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import com.artauction.bidding.domain.EventPublisher;
import com.artauction.bidding.domain.OutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Publishes outbox events to the durable {@code auction.events} topic exchange using
 * persistent delivery and synchronous RabbitMQ publisher confirms (0% data loss).
 */
@Component
class RabbitEventPublisher implements EventPublisher {

    private static final Logger log = LoggerFactory.getLogger(RabbitEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final String exchange;
    private final long confirmTimeoutMs;

    RabbitEventPublisher(
            RabbitTemplate rabbitTemplate,
            @Value("${bidding.events.exchange:auction.events}") String exchange,
            @Value("${bidding.outbox.confirm-timeout-ms:5000}") long confirmTimeoutMs) {
        this.rabbitTemplate = rabbitTemplate;
        this.exchange = exchange;
        this.confirmTimeoutMs = confirmTimeoutMs;
        this.rabbitTemplate.setReturnsCallback(returned -> log.debug(
                "Unrouted event returned from broker: exchange={}, routingKey={}, replyText={}",
                returned.getExchange(), returned.getRoutingKey(), returned.getReplyText()));
    }

    @Override
    public void publishConfirmed(OutboxEvent event) {
        CorrelationData correlationData = new CorrelationData(event.id().toString());
        Message message = MessageBuilder
                .withBody(event.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(event.id().toString())
                .build();

        rabbitTemplate.send(exchange, event.routingKey(), message, correlationData);

        try {
            CorrelationData.Confirm confirm = correlationData.getFuture().get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
            if (!confirm.ack()) {
                throw new IllegalStateException(
                        "Broker nacked event " + event.id() + ": " + confirm.reason());
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Broker publish confirmation failed for event " + event.id(), e);
        }
    }
}
