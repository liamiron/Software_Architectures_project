package com.artauction.bidding.domain;

/** Domain port for reliable message-broker publishing (implemented via RabbitMQ publisher confirms). */
public interface EventPublisher {

    /**
     * Publishes the outbox event and waits for broker confirmation.
     * Throws a runtime exception if the broker rejects or times out so the outbox row remains unpublished.
     */
    void publishConfirmed(OutboxEvent event);
}
