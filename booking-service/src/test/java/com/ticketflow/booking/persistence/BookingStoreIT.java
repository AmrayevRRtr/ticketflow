package com.ticketflow.booking.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.booking.domain.Booking;
import com.ticketflow.booking.domain.BookingItem;
import com.ticketflow.booking.domain.BookingStatus;
import com.ticketflow.booking.domain.BookingSummary;
import com.ticketflow.booking.domain.Money;
import com.ticketflow.booking.domain.StatusCount;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Runs the real Flyway migration (ddl-auto=validate checks the entities) and the store queries on PostgreSQL. */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({BookingStore.class, BookingEntityMapperImpl.class})
@Testcontainers(disabledWithoutDocker = true)
class BookingStoreIT {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);
    private static final Instant FROM = Instant.EPOCH;
    private static final Instant TO = Instant.parse("9999-12-31T00:00:00Z");

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final BookingStore store;
    private final EntityManager entityManager;

    @Autowired
    BookingStoreIT(BookingStore store, EntityManager entityManager) {
        this.store = store;
        this.entityManager = entityManager;
    }

    @Test
    void storesAndLoadsABookingWithItsItems() {
        Booking booking = booking(UUID.randomUUID(), UUID.randomUUID(), 3);
        store.insert(booking);
        entityManager.clear();

        Booking loaded = store.findById(booking.getId()).orElseThrow();

        assertThat(loaded.getStatus()).isEqualTo(BookingStatus.PENDING);
        assertThat(loaded.getTotal()).isEqualTo(new Money(15_000, "KZT"));
        assertThat(loaded.getShowStartsAt()).isEqualTo(booking.getShowStartsAt());
        assertThat(loaded.getItems()).containsExactlyInAnyOrderElementsOf(booking.getItems());
    }

    @Test
    void updateSavesTheNewStatusAndIncrementsTheVersion() {
        Booking booking = booking(UUID.randomUUID(), UUID.randomUUID(), 1);
        store.insert(booking);
        entityManager.clear();

        Booking loaded = store.findById(booking.getId()).orElseThrow();
        loaded.confirm(NOW);
        store.update(loaded);
        entityManager.clear();

        assertThat(store.findById(booking.getId()).orElseThrow().getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(entityManager.find(BookingEntity.class, booking.getId()).getVersion()).isEqualTo(1L);
    }

    @Test
    void searchFiltersByOwnerStatusAndShowWithoutLoadingItems() {
        UUID owner = UUID.randomUUID();
        UUID show = UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            store.insert(booking(owner, show, 2));
        }
        Booking confirmed = booking(owner, UUID.randomUUID(), 2);
        confirmed.confirm(NOW);
        store.insert(confirmed);
        store.insert(booking(UUID.randomUUID(), show, 2));
        entityManager.clear();

        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        Page<BookingSummary> page = store.search(owner, null, show, FROM, TO,
                PageRequest.of(0, 3, Sort.by(Sort.Order.desc("createdAt"))));

        assertThat(page.getContent()).hasSize(3).allSatisfy(summary -> {
            assertThat(summary.userId()).isEqualTo(owner);
            assertThat(summary.showId()).isEqualTo(show);
        });
        assertThat(page.getTotalElements()).isEqualTo(5);
        // One select for the page and one count: the number of queries does not grow with the page size.
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);

        assertThat(store.search(owner, BookingStatus.CONFIRMED, null, FROM, TO, PageRequest.of(0, 10)).getContent())
                .extracting(BookingSummary::id).containsExactly(confirmed.getId());
    }

    @Test
    void countsBookingsPerStatus() {
        Booking rejected = booking(UUID.randomUUID(), UUID.randomUUID(), 1);
        rejected.reject(NOW);
        store.insert(rejected);

        List<StatusCount> counts = store.countByStatus();

        assertThat(counts).extracting(StatusCount::status).contains(BookingStatus.REJECTED);
        assertThat(counts).allSatisfy(count -> assertThat(count.count()).isPositive());
    }

    private static Booking booking(UUID owner, UUID show, int seats) {
        List<BookingItem> items = IntStream.rangeClosed(1, seats)
                .mapToObj(i -> new BookingItem(UUID.randomUUID(), "B" + i, new Money(5_000, "KZT")))
                .toList();
        return Booking.create(owner, show, NOW.plus(Duration.ofDays(10)), items, NOW);
    }
}
