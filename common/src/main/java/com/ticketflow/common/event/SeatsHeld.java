package com.ticketflow.common.event;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** catalog-service held all seats of the booking; payment-service should charge. */
public record SeatsHeld(
        UUID messageId,
        Instant occurredAt,
        UUID bookingId,
        UUID userId,
        UUID showId,
        List<UUID> seatIds,
        long totalMinor,
        String currency,
        String paymentToken) implements InventoryEvent {

    public SeatsHeld {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(bookingId, "bookingId");
        seatIds = List.copyOf(seatIds);
    }
}
