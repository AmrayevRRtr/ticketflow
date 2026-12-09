package com.ticketflow.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class SeatTest {

    private final UUID booking = UUID.randomUUID();
    private final Seat available = Seat.available(UUID.randomUUID(), 2, 3, new Money(40000, "KZT"));

    @Test
    void availableSeatCanBeHeldAndSoldByTheMatchingBooking() {
        Seat held = available.hold(booking);
        Seat sold = held.sell(booking);

        assertThat(available.label()).isEqualTo("R2-S3");
        assertThat(available.status()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(held.status()).isEqualTo(SeatStatus.HELD);
        assertThat(held.bookingId()).isEqualTo(booking);
        assertThat(sold.status()).isEqualTo(SeatStatus.SOLD);
        assertThat(sold.bookingId()).isEqualTo(booking);
    }

    @Test
    void releasingAHoldMakesTheSeatAvailableForAnotherBooking() {
        Seat released = available.hold(booking).release(booking);
        UUID anotherBooking = UUID.randomUUID();

        assertThat(released).isEqualTo(available);
        assertThat(released.hold(anotherBooking).bookingId()).isEqualTo(anotherBooking);
    }

    @Test
    void availableSeatsCannotBeSoldOrReleasedWithoutAHold() {
        assertThatThrownBy(() -> available.sell(booking)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> available.release(booking)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> available.releaseSold(booking)).isInstanceOf(CatalogRuleException.class);
    }

    @Test
    void heldSeatsCannotBeHeldAgainOrChangedByAnotherBooking() {
        Seat held = available.hold(booking);
        UUID anotherBooking = UUID.randomUUID();

        assertThatThrownBy(() -> held.hold(booking)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> held.hold(anotherBooking)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> held.sell(anotherBooking)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> held.release(anotherBooking)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> held.releaseSold(booking)).isInstanceOf(CatalogRuleException.class);
    }

    @Test
    void onlyTheMatchingBookingCanReleaseASoldSeat() {
        Seat sold = available.hold(booking).sell(booking);

        assertThatThrownBy(() -> sold.hold(booking)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> sold.sell(booking)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> sold.release(booking)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> sold.releaseSold(UUID.randomUUID())).isInstanceOf(CatalogRuleException.class);
        assertThat(sold.releaseSold(booking)).isEqualTo(available);
    }
}
