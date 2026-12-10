package com.ticketflow.booking.domain;

import java.util.Objects;
import java.util.UUID;

public record BookingItem(UUID seatId, String label, Money price) {

    public BookingItem {
        Objects.requireNonNull(seatId, "seatId");
        Objects.requireNonNull(price, "price");
    }
}
