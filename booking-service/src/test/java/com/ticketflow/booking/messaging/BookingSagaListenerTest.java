package com.ticketflow.booking.messaging;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ticketflow.booking.application.BookingService;
import com.ticketflow.common.event.PaymentFailed;
import com.ticketflow.common.event.PaymentSucceeded;
import com.ticketflow.common.event.SeatsHeld;
import com.ticketflow.common.event.SeatsHoldRejected;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BookingSagaListenerTest {

    private final BookingService bookings = mock(BookingService.class);
    private final BookingSagaListener listener = new BookingSagaListener(bookings);
    private final UUID bookingId = UUID.randomUUID();

    @Test
    void paymentSucceededConfirmsTheBooking() {
        listener.onPaymentEvent(new PaymentSucceeded(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(),
                9_000, "KZT"));

        verify(bookings).confirmAfterPayment(bookingId);
    }

    @Test
    void paymentFailedCancelsTheBooking() {
        listener.onPaymentEvent(new PaymentFailed(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(),
                PaymentFailed.Reason.CARD_DECLINED));

        verify(bookings).cancelAfterFailedPayment(bookingId);
    }

    @Test
    void seatsHoldRejectedRejectsTheBooking() {
        listener.onInventoryEvent(new SeatsHoldRejected(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(),
                List.of(), SeatsHoldRejected.Reason.SEAT_UNAVAILABLE));

        verify(bookings).rejectAfterFailedHold(bookingId);
    }

    @Test
    void seatsHeldIsLeftToPaymentService() {
        listener.onInventoryEvent(new SeatsHeld(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(),
                UUID.randomUUID(), List.of(), 9_000, "KZT", "tok_ok"));

        verifyNoInteractions(bookings);
    }
}
