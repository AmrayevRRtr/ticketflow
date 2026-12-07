package com.ticketflow.common.event;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** catalog-service could not hold the seats; booking-service marks the booking REJECTED. */
public record SeatsHoldRejected(
        UUID messageId,
        Instant occurredAt,
        UUID bookingId,
        UUID showId,
        List<UUID> seatIds,
        Reason reason) implements InventoryEvent {

    public enum Reason { SEAT_UNAVAILABLE, SHOW_NOT_PUBLISHED, CONFLICT }

    public SeatsHoldRejected {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(reason, "reason");
        seatIds = List.copyOf(seatIds);
    }
}
