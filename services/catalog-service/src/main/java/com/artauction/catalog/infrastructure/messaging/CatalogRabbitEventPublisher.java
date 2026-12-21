package com.artauction.catalog.infrastructure.messaging;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import com.artauction.catalog.domain.CatalogEventPublisher;
import com.artauction.catalog.domain.OutboxEvent;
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

@Component
class CatalogRabbitEventPublisher implements CatalogEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(CatalogRabbitEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final String exchange;
    private final long confirmTimeoutMs;

    CatalogRabbitEventPublisher(
            RabbitTemplate rabbitTemplate,
            @Value("${catalog.events.exchange:auction.events}") String exchange,
            @Value("${catalog.outbox.confirm-timeout-ms:5000}") long confirmTimeoutMs) {
        this.rabbitTemplate = rabbitTemplate;
        this.exchange = exchange;
        this.confirmTimeoutMs = confirmTimeoutMs;
        this.rabbitTemplate.setReturnsCallback(returned -> log.debug(
                "Unrouted catalog event returned: exchange={}, routingKey={}",
                returned.getExchange(), returned.getRoutingKey()));
    }

    @Override
    public void publishConfirmed(OutboxEvent event) {
        CorrelationData correlation = new CorrelationData(event.id().toString());
        Message message = MessageBuilder
                .withBody(event.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(event.id().toString())
                .build();

        rabbitTemplate.send(exchange, event.routingKey(), message, correlation);
        try {
            CorrelationData.Confirm confirm = correlation.getFuture().get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
            if (!confirm.ack()) {
                throw new IllegalStateException("Broker nacked catalog event " + event.id() + ": " + confirm.reason());
            }
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Broker confirm failed for catalog event " + event.id(), ex);
        }
    }
}
