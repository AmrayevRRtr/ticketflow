package com.ticketflow.booking.domain;

import java.util.Objects;
import java.util.UUID;

/** One booked seat with its label and the price from the catalog quote. */
public record BookingItem(UUID seatId, String label, Money price) {

    public BookingItem {
        Objects.requireNonNull(seatId, "seatId");
        Objects.requireNonNull(price, "price");
    }
}
