package com.ticketflow.booking.domain;

import static com.ticketflow.booking.domain.BookingStatus.CANCELLED;
import static com.ticketflow.booking.domain.BookingStatus.CONFIRMED;
import static com.ticketflow.booking.domain.BookingStatus.PENDING;
import static com.ticketflow.booking.domain.BookingStatus.REJECTED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BookingStatusTest {

    @Test
    void onlyTheTransitionsOfTheContractAreAllowed() {
        assertThat(allowedFrom(PENDING)).containsExactlyInAnyOrder(CONFIRMED, CANCELLED, REJECTED);
        assertThat(allowedFrom(CONFIRMED)).containsExactly(CANCELLED);
        assertThat(allowedFrom(CANCELLED)).isEmpty();
        assertThat(allowedFrom(REJECTED)).isEmpty();
    }

    @Test
    void cancelledAndRejectedAreTerminal() {
        assertThat(EnumSet.allOf(BookingStatus.class)).filteredOn(BookingStatus::isTerminal)
                .containsExactlyInAnyOrder(CANCELLED, REJECTED);
    }

    private static Set<BookingStatus> allowedFrom(BookingStatus from) {
        Set<BookingStatus> allowed = EnumSet.noneOf(BookingStatus.class);
        for (BookingStatus next : BookingStatus.values()) {
            if (from.canMoveTo(next)) {
                allowed.add(next);
            }
        }
        return allowed;
    }
}
