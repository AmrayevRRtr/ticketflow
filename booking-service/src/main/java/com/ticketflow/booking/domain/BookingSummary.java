package com.ticketflow.booking.domain;

import java.time.Instant;
import java.util.UUID;

/** One row of the booking list: the booking without its items, read in a single query. */
public record BookingSummary(UUID id, UUID userId, UUID showId, BookingStatus status, long totalMinor,
                             String currency, Instant showStartsAt, Instant createdAt) {
}
