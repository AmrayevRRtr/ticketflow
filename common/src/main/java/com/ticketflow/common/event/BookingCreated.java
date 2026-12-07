package com.ticketflow.common.event;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** A PENDING booking was stored; catalog-service should hold the seats. */
public record BookingCreated(
        UUID messageId,
        Instant occurredAt,
        UUID bookingId,
        UUID userId,
        UUID showId,
        List<UUID> seatIds,
        long totalMinor,
        String currency,
        String paymentToken) implements BookingEvent {

    public BookingCreated {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(bookingId, "bookingId");
        seatIds = List.copyOf(seatIds);
    }
}
