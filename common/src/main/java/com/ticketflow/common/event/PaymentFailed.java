package com.ticketflow.common.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** The payment was declined; booking-service cancels the booking (compensation starts here). */
public record PaymentFailed(
        UUID messageId,
        Instant occurredAt,
        UUID bookingId,
        UUID paymentId,
        Reason reason) implements PaymentEvent {

    public enum Reason { CARD_DECLINED, UNKNOWN_TOKEN, INSUFFICIENT_FUNDS, PROVIDER_ERROR }

    public PaymentFailed {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(reason, "reason");
    }
}
