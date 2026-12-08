package com.ticketflow.common.event;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The booking is CANCELLED; catalog-service releases the seats. payment-service refunds the whole
 * payment only when refundEligible is true (decided by booking-service, contract v1.5); a
 * PAYMENT_FAILED cancellation always has refundEligible false.
 */
public record BookingCancelled(
        UUID messageId,
        Instant occurredAt,
        UUID bookingId,
        UUID userId,
        UUID showId,
        List<UUID> seatIds,
        Reason reason,
        boolean refundEligible) implements BookingEvent {

    public enum Reason { USER_REQUEST, PAYMENT_FAILED }

    public BookingCancelled {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(reason, "reason");
        seatIds = List.copyOf(seatIds);
    }
}
