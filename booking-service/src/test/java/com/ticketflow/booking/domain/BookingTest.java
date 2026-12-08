package com.ticketflow.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class BookingTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");
    private static final Instant SHOW_STARTS = NOW.plus(Duration.ofDays(7));
    private final UUID user = UUID.randomUUID();
    private final UUID show = UUID.randomUUID();

    @Test
    void aNewBookingIsPendingAndSumsTheSeatPrices() {
        Booking booking = Booking.create(user, show, SHOW_STARTS, items(2), NOW);

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.PENDING);
        assertThat(booking.getTotal()).isEqualTo(new Money(10_000, "KZT"));
        assertThat(booking.getItems()).hasSize(2);
        assertThat(booking.getCreatedAt()).isEqualTo(NOW);
        assertThat(booking.isOwnedBy(user)).isTrue();
    }

    @Test
    void sixSeatsAreAllowedButNotSevenOrNone() {
        assertThat(Booking.create(user, show, SHOW_STARTS, items(6), NOW).getItems()).hasSize(6);
        assertThatThrownBy(() -> Booking.create(user, show, SHOW_STARTS, items(7), NOW))
                .isInstanceOf(BookingRuleException.class);
        assertThatThrownBy(() -> Booking.create(user, show, SHOW_STARTS, List.of(), NOW))
                .isInstanceOf(BookingRuleException.class);
    }

    @Test
    void theSameSeatCannotBeBookedTwice() {
        List<BookingItem> duplicated = new ArrayList<>(items(1));
        duplicated.add(duplicated.getFirst());

        assertThatThrownBy(() -> Booking.create(user, show, SHOW_STARTS, duplicated, NOW))
                .isInstanceOf(BookingRuleException.class).hasMessageContaining("twice");
    }

    @Test
    void seatsInDifferentCurrenciesAreRejected() {
        List<BookingItem> mixed = List.of(
                new BookingItem(UUID.randomUUID(), "A1", new Money(100, "KZT")),
                new BookingItem(UUID.randomUUID(), "A2", new Money(100, "USD")));

        assertThatThrownBy(() -> Booking.create(user, show, SHOW_STARTS, mixed, NOW))
                .isInstanceOf(BookingRuleException.class);
    }

    @Test
    void aShowThatHasStartedCannotBeBooked() {
        assertThatThrownBy(() -> Booking.create(user, show, NOW, items(1), NOW))
                .isInstanceOf(BookingRuleException.class).hasMessageContaining("started");
    }

    @Test
    void pendingCanBeConfirmedRejectedOrCancelledAfterAFailedPayment() {
        Booking confirmed = pending();
        confirmed.confirm(NOW.plusSeconds(5));
        assertThat(confirmed.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(confirmed.getUpdatedAt()).isEqualTo(NOW.plusSeconds(5));

        Booking rejected = pending();
        rejected.reject(NOW);
        assertThat(rejected.getStatus()).isEqualTo(BookingStatus.REJECTED);

        Booking cancelled = pending();
        cancelled.cancelAfterPaymentFailure(NOW);
        assertThat(cancelled.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(cancelled.getCancelReason()).isEqualTo(CancelReason.PAYMENT_FAILED);
    }

    @Test
    void aTerminalBookingCannotChangeAgain() {
        Booking rejected = pending();
        rejected.reject(NOW);

        assertThatThrownBy(() -> rejected.confirm(NOW)).isInstanceOf(BookingRuleException.class);
        assertThatThrownBy(() -> rejected.cancelAfterPaymentFailure(NOW)).isInstanceOf(BookingRuleException.class);
        assertThat(rejected.getStatus()).isEqualTo(BookingStatus.REJECTED);
    }

    @Test
    void theUserCancelsAConfirmedBookingBeforeTheShow() {
        Booking booking = pending();
        booking.confirm(NOW);

        booking.cancelByUser(NOW.plusSeconds(60));

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(booking.getCancelReason()).isEqualTo(CancelReason.USER_REQUEST);
    }

    @Test
    void theUserCannotCancelAPendingBooking() {
        Booking booking = pending();

        assertThatThrownBy(() -> booking.cancelByUser(NOW))
                .isInstanceOf(BookingRuleException.class).hasMessageContaining("CONFIRMED");
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.PENDING);
    }

    @Test
    void theUserCannotCancelOnceTheShowHasStarted() {
        Booking booking = pending();
        booking.confirm(NOW);

        assertThatThrownBy(() -> booking.cancelByUser(SHOW_STARTS))
                .isInstanceOf(BookingRuleException.class).hasMessageContaining("started");
        assertThatThrownBy(() -> booking.cancelByUser(SHOW_STARTS.plusSeconds(1)))
                .isInstanceOf(BookingRuleException.class);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void aCancelledBookingCannotBeCancelledAgain() {
        Booking booking = pending();
        booking.confirm(NOW);
        booking.cancelByUser(NOW);

        assertThatThrownBy(() -> booking.cancelByUser(NOW)).isInstanceOf(BookingRuleException.class);
    }

    private Booking pending() {
        return Booking.create(user, show, SHOW_STARTS, items(2), NOW);
    }

    private static List<BookingItem> items(int count) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(i -> new BookingItem(UUID.randomUUID(), "A" + i, new Money(5_000, "KZT")))
                .toList();
    }
}
