package com.ticketflow.common.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** The payment was charged; booking-service confirms the booking. */
public record PaymentSucceeded(
        UUID messageId,
        Instant occurredAt,
        UUID bookingId,
        UUID paymentId,
        long totalMinor,
        String currency) implements PaymentEvent {

    public PaymentSucceeded {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(bookingId, "bookingId");
    }
}
