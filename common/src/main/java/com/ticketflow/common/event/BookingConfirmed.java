package com.ticketflow.common.event;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The payment succeeded and the booking is CONFIRMED; catalog-service marks the seats SOLD. */
public record BookingConfirmed(
        UUID messageId,
        Instant occurredAt,
        UUID bookingId,
        UUID userId,
        UUID showId,
        List<UUID> seatIds) implements BookingEvent {

    public BookingConfirmed {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(bookingId, "bookingId");
        seatIds = List.copyOf(seatIds);
    }
}
