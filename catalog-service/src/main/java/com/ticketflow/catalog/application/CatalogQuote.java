package com.ticketflow.catalog.application;

import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.ShowStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CatalogQuote(UUID showId, ShowStatus status, Instant startsAt,
                           String currency, long totalMinor, List<Seat> seats) {

    public CatalogQuote {
        seats = List.copyOf(seats);
    }
}
