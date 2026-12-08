package com.ticketflow.catalog.domain;

import static com.ticketflow.catalog.domain.ShowStatus.DRAFT;
import static com.ticketflow.catalog.domain.ShowStatus.PUBLISHED;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record Show(UUID id, UUID ownerId, String title, String city, Instant startsAt, ShowStatus status) {

    public Show {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        title = requiredText(title, 200, "Title");
        city = requiredText(city, 100, "City");
        Objects.requireNonNull(startsAt, "startsAt");
        Objects.requireNonNull(status, "status");
    }

    public static Show draft(UUID ownerId, String title, String city, Instant startsAt) {
        return new Show(UUID.randomUUID(), ownerId, title, city, startsAt, DRAFT);
    }

    public Show update(String newTitle, String newCity, Instant newStartsAt) {
        return new Show(id, ownerId, newTitle, newCity, newStartsAt, status);
    }

    public Show publish(boolean hasSeats, Instant now) {
        if (status != DRAFT) {
            throw new CatalogRuleException("Only a draft show can be published");
        }
        if (!hasSeats) {
            throw new CatalogRuleException("A show needs seats before it can be published");
        }
        if (startsAt.isBefore(now)) {
            throw new CatalogRuleException("A show cannot be published after it starts");
        }
        return new Show(id, ownerId, title, city, startsAt, PUBLISHED);
    }

    public List<Seat> generateSeats(boolean hasSeats, int rows, int seatsPerRow, Money price) {
        if (hasSeats) {
            throw new CatalogRuleException("This show already has a seat map");
        }
        if (rows < 1 || rows > 50 || seatsPerRow < 1 || seatsPerRow > 50) {
            throw new IllegalArgumentException("Rows and seats per row must be between 1 and 50");
        }
        List<Seat> seats = new ArrayList<>(rows * seatsPerRow);
        for (int row = 1; row <= rows; row++) {
            for (int number = 1; number <= seatsPerRow; number++) {
                seats.add(Seat.available(id, row, number, price));
            }
        }
        return List.copyOf(seats);
    }

    public void ensureDeletable(boolean hasSoldSeat) {
        if (hasSoldSeat) {
            throw new CatalogRuleException("A show with sold seats cannot be deleted");
        }
    }

    private static String requiredText(String value, int maxLength, String name) {
        if (value == null || value.isBlank() || value.strip().length() > maxLength) {
            throw new IllegalArgumentException(name + " must contain between 1 and " + maxLength + " characters");
        }
        return value.strip();
    }
}
