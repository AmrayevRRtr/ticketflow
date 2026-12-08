package com.ticketflow.booking.domain;

import java.util.Set;

/** Booking statuses and the allowed transitions of contract section 4. */
public enum BookingStatus {
    PENDING,
    CONFIRMED,
    CANCELLED,
    REJECTED;

    /** PENDING -> CONFIRMED, CANCELLED or REJECTED; CONFIRMED -> CANCELLED; nothing else. */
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
