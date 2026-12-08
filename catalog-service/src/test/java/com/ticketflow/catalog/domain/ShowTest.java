package com.ticketflow.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ShowTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");
    private final UUID owner = UUID.randomUUID();
    private final Show show = Show.draft(owner, " Evening set ", " Almaty ", NOW.plusSeconds(3600));

    @Test
    void draftOwnsATitleCityAndStartTimeAndCanBeUpdated() {
        Show edited = show.update("Evening concert", "Astana", NOW.plusSeconds(7200));

        assertThat(show.title()).isEqualTo("Evening set");
        assertThat(show.city()).isEqualTo("Almaty");
        assertThat(edited.id()).isEqualTo(show.id());
        assertThat(edited.ownerId()).isEqualTo(owner);
        assertThat(edited.title()).isEqualTo("Evening concert");
        assertThat(edited.city()).isEqualTo("Astana");
        assertThat(edited.startsAt()).isEqualTo(NOW.plusSeconds(7200));
        assertThat(edited.status()).isEqualTo(ShowStatus.DRAFT);
    }

    @Test
    void createsTheSeatMapWithUniqueCoordinatesAndTheSelectedPrice() {
        Money price = new Money(50000, "KZT");
        List<Seat> seats = show.generateSeats(false, 50, 50, price);

        assertThat(seats).hasSize(2500).allSatisfy(seat -> {
            assertThat(seat.showId()).isEqualTo(show.id());
            assertThat(seat.price()).isEqualTo(price);
            assertThat(seat.status()).isEqualTo(SeatStatus.AVAILABLE);
        });
        assertThat(seats).extracting(Seat::label).doesNotHaveDuplicates();
        assertThat(seats.getLast().label()).isEqualTo("R50-S50");
    }

    @Test
    void rejectsInvalidCoordinatesAndReplacingAnExistingSeatMap() {
        Money price = new Money(50, "KZT");

        assertThatIllegalArgumentException().isThrownBy(() -> show.generateSeats(false, 0, 1, price));
        assertThatIllegalArgumentException().isThrownBy(() -> show.generateSeats(false, 1, 51, price));
        assertThatThrownBy(() -> show.generateSeats(true, 1, 1, price)).isInstanceOf(CatalogRuleException.class);
    }

    @Test
    void publishesADraftWithSeatsAndAFutureStart() {
        Show published = show.publish(true, NOW);

        assertThat(published.status()).isEqualTo(ShowStatus.PUBLISHED);
        assertThat(published.id()).isEqualTo(show.id());
        assertThat(published.startsAt()).isEqualTo(show.startsAt());
        assertThatThrownBy(() -> published.publish(true, NOW)).isInstanceOf(CatalogRuleException.class);
    }

    @Test
    void rejectsPublishingWithoutSeatsAfterTheStartOrAfterCancellation() {
        Show cancelled = new Show(show.id(), owner, show.title(), show.city(), show.startsAt(), ShowStatus.CANCELLED);

        assertThatThrownBy(() -> show.publish(false, NOW)).isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> show.publish(true, show.startsAt().plusSeconds(1)))
                .isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> cancelled.publish(true, NOW)).isInstanceOf(CatalogRuleException.class);
    }

    @Test
    void blocksDeletionWhenAnySeatIsSold() {
        assertThatCode(() -> show.ensureDeletable(false)).doesNotThrowAnyException();
        assertThatThrownBy(() -> show.ensureDeletable(true)).isInstanceOf(CatalogRuleException.class);
    }
}
