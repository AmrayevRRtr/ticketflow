package com.ticketflow.booking.domain;

import java.util.Set;

public enum BookingStatus {
    PENDING,
    CONFIRMED,
    CANCELLED,
    REJECTED;

    /** Allowed: PENDING to CONFIRMED, CANCELLED or REJECTED, and CONFIRMED to CANCELLED. */
    public boolean canMoveTo(BookingStatus next) {
        return switch (this) {
            case PENDING -> Set.of(CONFIRMED, CANCELLED, REJECTED).contains(next);
            case CONFIRMED -> next == CANCELLED;
            case CANCELLED, REJECTED -> false;
        };
    }

    /** No transition leaves a terminal status, so a late event for such a booking can be ignored. */
    public boolean isTerminal() {
        return this == CANCELLED || this == REJECTED;
    }
}
