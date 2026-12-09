package com.ticketflow.catalog.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.catalog.application.SeatHoldService;
import com.ticketflow.common.event.BookingCreated;
import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.kafka.EventPublisher;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CatalogBookingListenerTest {

    @Test
    void propagatesBrokerFailureAndReusesTheMessageIdWhenTheListenerRetries() throws Exception {
        var holds = mock(SeatHoldService.class);
        var publisher = mock(EventPublisher.class);
        Instant now = Instant.parse("2030-01-01T00:00:00Z");
        var listener = new CatalogBookingListener(holds, publisher);
        var booking = new BookingCreated(UUID.randomUUID(), now, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), List.of(UUID.randomUUID()), 5_000, "KZT", "tok_ok");
        var brokerFailure = new IllegalStateException("Broker unavailable");

        var pending = Optional.of(new SeatHoldService.HoldResponse(SeatHoldService.Outcome.HELD, now));
        when(holds.hold(booking)).thenReturn(pending, pending, Optional.empty());
        when(publisher.publish(any(TicketFlowEvent.class))).thenReturn(
                CompletableFuture.failedFuture(brokerFailure), CompletableFuture.completedFuture(null));

        assertThatThrownBy(() -> listener.onBookingEvent(booking))
                .isInstanceOf(ExecutionException.class)
                .hasCause(brokerFailure);
        verify(holds, never()).markHoldPublished(booking.messageId());

        listener.onBookingEvent(booking);
        listener.onBookingEvent(booking);
        verify(holds).markHoldPublished(booking.messageId());

        var responses = ArgumentCaptor.forClass(TicketFlowEvent.class);
        verify(publisher, times(2)).publish(responses.capture());
        assertThat(responses.getAllValues().get(0)).isEqualTo(responses.getAllValues().get(1));
    }
}
