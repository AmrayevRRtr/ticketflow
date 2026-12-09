package com.ticketflow.booking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.booking.persistence.OutboxMessage;
import com.ticketflow.booking.persistence.OutboxStore;
import com.ticketflow.common.event.BookingConfirmed;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.kafka.EventPublisher;
import com.ticketflow.common.logging.CorrelationId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.kafka.support.SendResult;

class OutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    private final OutboxStore outbox = mock(OutboxStore.class);
    private final EventPublisher publisher = mock(EventPublisher.class);
    private final OutboxRelay relay = new OutboxRelay(outbox, publisher,
            new BookingProperties(24, new BookingProperties.Outbox(Duration.ofMillis(500), 10)),
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final OutboxMessage first = message();
    private final OutboxMessage second = message();
    private final OutboxMessage third = message();

    @Test
    void sendsTheBatchInOrderAndMarksItPublished() {
        when(outbox.lockUnpublished(10)).thenReturn(List.of(first, second));
        when(publisher.publish(any(), any())).thenReturn(sent());

        relay.relay();

        InOrder order = inOrder(publisher, outbox);
        order.verify(publisher).publish(Topics.BOOKING_EVENTS, first.event());
        order.verify(publisher).publish(Topics.BOOKING_EVENTS, second.event());
        order.verify(outbox).markPublished(List.of(first.id(), second.id()), NOW);
    }

    @Test
    void stopsAtTheFirstFailureSoTheRestKeepsItsOrder() {
        when(outbox.lockUnpublished(10)).thenReturn(List.of(first, second, third));
        when(publisher.publish(Topics.BOOKING_EVENTS, first.event())).thenReturn(sent());
        when(publisher.publish(Topics.BOOKING_EVENTS, second.event()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("Kafka is down")));

        relay.relay();

        verify(publisher, never()).publish(Topics.BOOKING_EVENTS, third.event());
        verify(outbox).markPublished(List.of(first.id()), NOW);
    }

    @Test
    void sendsWithTheCorrelationIdOfTheOriginalRequest() {
        OutboxMessage traced = new OutboxMessage(first.id(), first.topic(), first.event(), "req-42");
        when(outbox.lockUnpublished(10)).thenReturn(List.of(traced));
        List<String> seen = new ArrayList<>();
        when(publisher.publish(any(), any())).thenAnswer(call -> {
            seen.add(CorrelationId.current());
            return sent();
        });

        relay.relay();

        assertThat(seen).containsExactly("req-42");
        assertThat(CorrelationId.current()).isNull();
    }

    @Test
    void doesNothingWhenTheOutboxIsEmptyOrTheFirstSendFails() {
        when(outbox.lockUnpublished(10)).thenReturn(List.of());
        relay.relay();

        when(outbox.lockUnpublished(10)).thenReturn(List.of(first));
        when(publisher.publish(any(), any()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("Kafka is down")));
        relay.relay();

        verify(outbox, never()).markPublished(any(), any());
    }

    private static OutboxMessage message() {
        UUID messageId = UUID.randomUUID();
        return new OutboxMessage(messageId, Topics.BOOKING_EVENTS, new BookingConfirmed(messageId, NOW,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(UUID.randomUUID())), null);
    }

    private static CompletableFuture<SendResult<Object, Object>> sent() {
        return CompletableFuture.completedFuture(null);
    }
}
