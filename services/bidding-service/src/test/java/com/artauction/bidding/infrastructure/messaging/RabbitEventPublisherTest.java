package com.artauction.bidding.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.UUID;

import com.artauction.bidding.domain.BiddingEvents;
import com.artauction.bidding.domain.OutboxEvent;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

/** Unit tests for RabbitEventPublisher failure/nack handling (ensures 0% data loss on broker rejection). */
class RabbitEventPublisherTest {

    @Test
    void throwsWhenBrokerNacksPublishConfirm() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        doAnswer(inv -> {
            CorrelationData cd = inv.getArgument(3);
            cd.getFuture().complete(new CorrelationData.Confirm(false, "disk full"));
            return null;
        }).when(template).send(eq("auction.events"), eq(BiddingEvents.BID_PLACED), any(Message.class), any(CorrelationData.class));

        RabbitEventPublisher publisher = new RabbitEventPublisher(template, "auction.events", 1000L);
        OutboxEvent event = OutboxEvent.pending(UUID.randomUUID(), BiddingEvents.BID_PLACED, "{}", Instant.now());

        assertThatThrownBy(() -> publisher.publishConfirmed(event))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nacked");
    }

    @Test
    void throwsWhenBrokerConfirmTimesOut() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        RabbitEventPublisher publisher = new RabbitEventPublisher(template, "auction.events", 50L);
        OutboxEvent event = OutboxEvent.pending(UUID.randomUUID(), BiddingEvents.BID_PLACED, "{}", Instant.now());

        assertThatThrownBy(() -> publisher.publishConfirmed(event))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("confirmation failed");
    }
}
