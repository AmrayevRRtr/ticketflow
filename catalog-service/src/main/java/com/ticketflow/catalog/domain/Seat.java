package com.ticketflow.catalog.domain;

import static com.ticketflow.catalog.domain.SeatStatus.AVAILABLE;
import static com.ticketflow.catalog.domain.SeatStatus.HELD;
import static com.ticketflow.catalog.domain.SeatStatus.SOLD;

import java.util.Objects;
import java.util.UUID;

public record Seat(UUID id, UUID showId, int rowNumber, int seatNumber, Money price,
                   SeatStatus status, UUID bookingId) {

    public Seat {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(showId, "showId");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(status, "status");
        if (rowNumber < 1 || rowNumber > 50 || seatNumber < 1 || seatNumber > 50) {
            throw new IllegalArgumentException("Seat coordinates must be between 1 and 50");
        }
        if ((status == AVAILABLE) != (bookingId == null)) {
            throw new IllegalArgumentException("Only held and sold seats can have a booking");
        }
    }

    public static Seat available(UUID showId, int rowNumber, int seatNumber, Money price) {
        return new Seat(UUID.randomUUID(), showId, rowNumber, seatNumber, price, AVAILABLE, null);
    }

    public String label() {
        return "R" + rowNumber + "-S" + seatNumber;
    }

    public Seat hold(UUID booking) {
        if (status != AVAILABLE) {
            throw new CatalogRuleException("Seat " + id + " is not available");
        }
        return new Seat(id, showId, rowNumber, seatNumber, price, HELD, Objects.requireNonNull(booking, "booking"));
    }

    public Seat sell(UUID booking) {
        requireBookingState(booking, HELD);
        return new Seat(id, showId, rowNumber, seatNumber, price, SOLD, bookingId);
    }

    public Seat release(UUID booking) {
        requireBookingState(booking, HELD);
        return availableAgain();
    }

    public Seat releaseSold(UUID booking) {
        requireBookingState(booking, SOLD);
        return availableAgain();
    }

    private Seat availableAgain() {
        return new Seat(id, showId, rowNumber, seatNumber, price, AVAILABLE, null);
    }

    private void requireBookingState(UUID booking, SeatStatus expected) {
        if (status != expected || !Objects.equals(bookingId, booking)) {
            throw new CatalogRuleException("Seat " + id + " is not " + expected + " for this booking");
        }
    }
}
