package com.ticketflow.catalog.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.catalog.application.SeatHoldService;
import com.ticketflow.common.event.BookingCreated;
import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.kafka.EventPublisher;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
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
        var listener = new CatalogBookingListener(holds, publisher, Clock.fixed(now, ZoneOffset.UTC));
        var booking = new BookingCreated(UUID.randomUUID(), now, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), List.of(UUID.randomUUID()), 5_000, "KZT", "tok_ok");
        var brokerFailure = new IllegalStateException("Broker unavailable");

        when(holds.hold(booking.bookingId(), booking.showId(), booking.seatIds()))
                .thenReturn(SeatHoldService.Outcome.HELD);
        when(publisher.publish(any(TicketFlowEvent.class))).thenReturn(
                CompletableFuture.failedFuture(brokerFailure), CompletableFuture.completedFuture(null));

        assertThatThrownBy(() -> listener.onBookingEvent(booking))
                .isInstanceOf(ExecutionException.class)
                .hasCause(brokerFailure);
        listener.onBookingEvent(booking);

        var responses = ArgumentCaptor.forClass(TicketFlowEvent.class);
        verify(publisher, times(2)).publish(responses.capture());
        assertThat(responses.getAllValues().get(0).messageId())
                .isEqualTo(responses.getAllValues().get(1).messageId());
    }
}
