package com.ticketflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.catalog.application.CatalogStore;
import com.ticketflow.catalog.application.SeatHoldService;
import com.ticketflow.catalog.application.SeatHoldService.Outcome;
import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.common.event.BookingCreated;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {
        "ticketflow.security.jwt.secret=catalog-persistence-test-placeholder-secret",
        "ticketflow.security.jwt.issuer=ticketflow-catalog-persistence-it",
        "ticketflow.security.jwt.ttl-minutes=15",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.kafka.admin.auto-create=false",
        "spring.kafka.listener.auto-startup=false"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@MockitoSpyBean(types = CatalogStore.class)
@Testcontainers(disabledWithoutDocker = true)
class CatalogPersistenceIT {

    private static final String SHOWS = "/api/v1/shows";
    private static final UUID OWNER_ID = UUID.fromString("00000000-0000-0000-0000-00000000b001");
    private static final OffsetDateTime STARTS_AT = OffsetDateTime.parse("2099-01-01T18:00:00Z");

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mvc;
    private final JdbcTemplate database;
    private final Statistics statistics;
    private final CatalogStore store;
    private final SeatHoldService holds;

    @Autowired
    CatalogPersistenceIT(MockMvc mvc, JdbcTemplate database, EntityManagerFactory entityManagerFactory,
                         CatalogStore store, SeatHoldService holds) {
        this.mvc = mvc;
        this.database = database;
        this.statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        this.store = store;
        this.holds = holds;
    }

    @Test
    void concurrentHoldsConflictAndOnlyTheWinnerKeepsBothSeats() throws Exception {
        ShowFixture show = showWithSeats("Race city", 3);
        UUID firstSeat = show.seatIds().get(0);
        UUID secondSeat = show.seatIds().get(1);
        UUID sharedSeat = show.seatIds().get(2);
        BookingCreated first = booking(show.id(), List.of(firstSeat, sharedSeat));
        BookingCreated second = booking(show.id(), List.of(secondSeat, sharedSeat));
        var bothRead = new CyclicBarrier(2);

        doAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<Seat> snapshot = (List<Seat>) invocation.callRealMethod();
            assertThat(snapshot).hasSize(2).allMatch(seat -> seat.status() == SeatStatus.AVAILABLE);
            // Both transactions must read the original versions before either can update a seat.
            bothRead.await(10, TimeUnit.SECONDS);
            return snapshot;
        }).when(store).findSeatsByIds(eq(show.id()), anyCollection());

        Outcome firstOutcome;
        Outcome secondOutcome;
        try (var workers = Executors.newFixedThreadPool(2)) {
            var firstAttempt = workers.submit(() -> holds.hold(first).orElseThrow().outcome());
            var secondAttempt = workers.submit(() -> holds.hold(second).orElseThrow().outcome());
            firstOutcome = firstAttempt.get(20, TimeUnit.SECONDS);
            secondOutcome = secondAttempt.get(20, TimeUnit.SECONDS);
        }

        assertThat(List.of(firstOutcome, secondOutcome)).containsExactlyInAnyOrder(Outcome.HELD, Outcome.CONFLICT);
        BookingCreated winner = firstOutcome == Outcome.HELD ? first : second;
        UUID winnerSeat = winner.seatIds().getFirst();
        UUID loserSeat = firstOutcome == Outcome.HELD ? secondSeat : firstSeat;
        assertThat(seatState(sharedSeat)).isEqualTo(new SeatState("HELD", winner.bookingId(), 1));
        assertThat(seatState(winnerSeat)).isEqualTo(new SeatState("HELD", winner.bookingId(), 1));
        assertThat(seatState(loserSeat)).isEqualTo(new SeatState("AVAILABLE", null, 0));
    }

    @Test
    void showListQueryCountStaysConstantAsThePageGrows() throws Exception {
        String city = "Show-list city " + UUID.randomUUID();
        for (int index = 0; index < 10; index++) {
            showWithSeats(city, 2);
        }

        long singleShow = showListStatements(city, 1);
        long severalShows = showListStatements(city, 8);

        assertThat(severalShows).as("page query and total count").isEqualTo(singleShow).isBetween(1L, 2L);
    }

    @Test
    void filteredSeatListQueryCountStaysConstantAsTheSeatMapGrows() throws Exception {
        ShowFixture small = showWithSeats("Small-map city", 1);
        insertSeat(small.id(), 2, SeatStatus.HELD, UUID.randomUUID());
        ShowFixture large = showWithSeats("Large-map city", 12);
        insertSeat(large.id(), 13, SeatStatus.HELD, UUID.randomUUID());

        long singleSeat = availableSeatListStatements(small.id(), 1);
        long severalSeats = availableSeatListStatements(large.id(), 12);

        assertThat(severalSeats).as("show lookup and one filtered seat query")
                .isEqualTo(singleSeat).isBetween(1L, 2L);
    }

    private long showListStatements(String city, int size) throws Exception {
        statistics.clear();
        mvc.perform(get(SHOWS).with(attendee()).param("city", city)
                        .param("status", "PUBLISHED").param("size", Integer.toString(size)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(size))
                .andExpect(jsonPath("$.totalElements").value(10));
        return statistics.getPrepareStatementCount();
    }

    private long availableSeatListStatements(UUID showId, int seats) throws Exception {
        statistics.clear();
        mvc.perform(get(SHOWS + "/{id}/seats", showId).with(attendee()).param("status", "AVAILABLE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(seats))
                .andExpect(jsonPath("$[?(@.status != 'AVAILABLE')]").isEmpty());
        return statistics.getPrepareStatementCount();
    }

    private ShowFixture showWithSeats(String city, int seatCount) {
        UUID showId = UUID.randomUUID();
        database.update("""
                insert into shows (id, owner_id, title, city, starts_at, status)
                values (?, ?, 'Database test show', ?, ?, 'PUBLISHED')
                """, showId, OWNER_ID, city, STARTS_AT);
        List<UUID> seats = new ArrayList<>(seatCount);
        for (int number = 1; number <= seatCount; number++) {
            seats.add(insertSeat(showId, number, SeatStatus.AVAILABLE, null));
        }
        return new ShowFixture(showId, seats);
    }

    private UUID insertSeat(UUID showId, int seatNumber, SeatStatus status, UUID bookingId) {
        UUID seatId = UUID.randomUUID();
        database.update("""
                insert into seats (id, show_id, row_number, seat_number, price_minor, currency, status, booking_id)
                values (?, ?, 1, ?, 10000, 'KZT', ?, ?)
                """, seatId, showId, seatNumber, status.name(), bookingId);
        return seatId;
    }

    private SeatState seatState(UUID seatId) {
        return database.queryForObject("select status, booking_id, version from seats where id = ?",
                (result, row) -> new SeatState(result.getString("status"),
                        result.getObject("booking_id", UUID.class), result.getLong("version")), seatId);
    }

    private static BookingCreated booking(UUID showId, List<UUID> seats) {
        return new BookingCreated(UUID.randomUUID(), Instant.now(), UUID.randomUUID(), UUID.randomUUID(),
                showId, seats, 20_000, "KZT", "tok_ok");
    }

    private static RequestPostProcessor attendee() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"));
    }

    private record ShowFixture(UUID id, List<UUID> seatIds) {
    }

    private record SeatState(String status, UUID bookingId, long version) {
    }
}
