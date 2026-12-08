package com.ticketflow.booking.application;

import com.ticketflow.booking.domain.Booking;
import com.ticketflow.common.event.BookingCancelled;
import com.ticketflow.common.event.BookingConfirmed;
import com.ticketflow.common.event.BookingCreated;
import java.time.Instant;
import java.util.UUID;

/** Builds the Kafka events of booking.events from a Booking. Every event gets a new messageId. */
final class BookingEvents {

    private BookingEvents() {
    }

    static BookingCreated created(Booking booking, String paymentToken, Instant now) {
        return new BookingCreated(UUID.randomUUID(), now, booking.getId(), booking.getUserId(), booking.getShowId(),
                booking.seatIds(), booking.getTotal().amountMinor(), booking.getTotal().currency(), paymentToken);
    }

    static BookingConfirmed confirmed(Booking booking, Instant now) {
        return new BookingConfirmed(UUID.randomUUID(), now, booking.getId(), booking.getUserId(), booking.getShowId(),
                booking.seatIds());
    }

    /** refundEligible comes from the booking: true only for an early enough user cancellation. */
    static BookingCancelled cancelled(Booking booking, Instant now) {
        return new BookingCancelled(UUID.randomUUID(), now, booking.getId(), booking.getUserId(),
                booking.getShowId(), booking.seatIds(),
                BookingCancelled.Reason.valueOf(booking.getCancelReason().name()), booking.isRefundEligible());
    }
}
