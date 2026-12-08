package com.ticketflow.common.event;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The booking is CANCELLED; catalog-service releases the seats, payment-service refunds on USER_REQUEST. */
public record BookingCancelled(
        UUID messageId,
        Instant occurredAt,
        UUID bookingId,
        UUID userId,
        UUID showId,
        List<UUID> seatIds,
        Reason reason) implements BookingEvent {

    public enum Reason { USER_REQUEST, PAYMENT_FAILED }

    public BookingCancelled {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(reason, "reason");
        seatIds = List.copyOf(seatIds);
    }
}
