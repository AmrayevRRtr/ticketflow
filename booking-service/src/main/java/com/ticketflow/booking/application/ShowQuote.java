package com.ticketflow.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The answer of catalog-service GET /shows/{id}/quote (contract section 4). */
public record ShowQuote(UUID showId, String status, Instant startsAt, String currency, long totalMinor,
                        List<SeatQuote> seats) {

    public static final String PUBLISHED = "PUBLISHED";
    public static final String AVAILABLE = "AVAILABLE";

    public record SeatQuote(UUID seatId, String label, long priceMinor, String status) {
    }
}
