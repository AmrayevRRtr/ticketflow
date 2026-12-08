package com.ticketflow.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.ticketflow.catalog.domain.Money;
import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.catalog.domain.Show;
import com.ticketflow.catalog.domain.ShowStatus;
import com.ticketflow.common.error.ConflictException;
import com.ticketflow.common.error.ForbiddenException;
import com.ticketflow.common.error.NotFoundException;
import com.ticketflow.common.security.CurrentUser;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class CatalogServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    private final UUID ownerId = UUID.randomUUID();
    private final Show show = Show.draft(ownerId, "Show title", "Almaty", NOW.plusSeconds(3600));

    @Mock
    private CatalogStore store;

    private CatalogService service;

    @BeforeEach
    void setUp() {
        service = new CatalogService(store, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void createsADraftOwnedByTheAuthenticatedOrganiser() {
        when(store.saveShow(any(Show.class))).thenAnswer(call -> call.getArgument(0));

        Show result = service.create(show.title(), show.city(), show.startsAt(), user(ownerId, "ORGANISER"));

        assertThat(result.ownerId()).isEqualTo(ownerId);
        assertThat(result.status()).isEqualTo(ShowStatus.DRAFT);
        verify(store).saveShow(result);
    }

    @Test
    void preventsAnAttendeeFromCreatingShows() {
        assertThatThrownBy(() -> service.create(show.title(), show.city(), show.startsAt(), user(ownerId, "ATTENDEE")))
                .isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(store);
    }

    @Test
    void rejectsAnOrganiserEditingAnotherOrganisersShow() {
        when(store.lockShow(show.id())).thenReturn(Optional.of(show));

        assertThatThrownBy(() -> service.update(show.id(), "Updated", "Astana", show.startsAt(),
                user(UUID.randomUUID(), "ORGANISER"))).isInstanceOf(ForbiddenException.class);
        verify(store).lockShow(show.id());
        verifyNoMoreInteractions(store);
    }

    @Test
    void allowsAnAdminToEditAnotherOrganisersShow() {
        when(store.lockShow(show.id())).thenReturn(Optional.of(show));
        when(store.saveShow(any(Show.class))).thenAnswer(call -> call.getArgument(0));

        Show result = service.update(show.id(), "Updated", "Astana", show.startsAt(), user(UUID.randomUUID(), "ADMIN"));

        assertThat(result.title()).isEqualTo("Updated");
        assertThat(result.ownerId()).isEqualTo(ownerId);
    }

    @Test
    void raisesAConflictWhenPublishingWithoutSeats() {
        when(store.lockShow(show.id())).thenReturn(Optional.of(show));

        assertThatThrownBy(() -> service.publish(show.id(), user(ownerId, "ORGANISER")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void savesTheNewSeatMapForTheOwner() {
        when(store.lockShow(show.id())).thenReturn(Optional.of(show));

        List<Seat> seats = service.generateSeats(show.id(), 2, 3, new Money(10, "KZT"), user(ownerId, "ORGANISER"));

        assertThat(seats).hasSize(6);
        verify(store).saveSeats(seats);
    }

    @Test
    void raisesAConflictWhenDeletingAShowWithSoldSeats() {
        when(store.lockShow(show.id())).thenReturn(Optional.of(show));
        when(store.hasSeatStatus(show.id(), SeatStatus.SOLD)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(show.id(), user(ownerId, "ORGANISER")))
                .isInstanceOf(ConflictException.class);
        verify(store).lockShow(show.id());
        verify(store).hasSeatStatus(show.id(), SeatStatus.SOLD);
        verifyNoMoreInteractions(store);
    }

    @Test
    void quotesPricesAndStatesInTheRequestedOrderWithOneSeatLookup() {
        Seat first = Seat.available(show.id(), 1, 1, new Money(10, "KZT"));
        Seat second = Seat.available(show.id(), 1, 2, new Money(25, "KZT")).hold(UUID.randomUUID());
        List<UUID> requested = List.of(second.id(), first.id());
        when(store.findShow(show.id())).thenReturn(Optional.of(show));
        when(store.findSeatsByIds(show.id(), requested)).thenReturn(List.of(first, second));

        CatalogQuote quote = service.quote(show.id(), requested);

        assertThat(quote.showId()).isEqualTo(show.id());
        assertThat(quote.currency()).isEqualTo("KZT");
        assertThat(quote.totalMinor()).isEqualTo(35);
        assertThat(quote.seats()).containsExactly(second, first);
        verify(store).findShow(show.id());
        verify(store).findSeatsByIds(show.id(), requested);
        verifyNoMoreInteractions(store);
    }

    @Test
    void rejectsAnUnknownSeatAndADuplicateSeatId() {
        UUID missing = UUID.randomUUID();
        when(store.findShow(show.id())).thenReturn(Optional.of(show));
        when(store.findSeatsByIds(show.id(), List.of(missing))).thenReturn(List.of());

        assertThatThrownBy(() -> service.quote(show.id(), List.of(missing))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.quote(show.id(), List.of(missing, missing)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void forwardsSearchFiltersAndValidatesBoundsAndSort() {
        PageRequest page = PageRequest.of(0, 20, Sort.by("startsAt"));
        when(store.findShows("show", "Almaty", ShowStatus.DRAFT, NOW, show.startsAt(), page))
                .thenReturn(Page.empty(page));

        assertThat(service.search("show", "Almaty", ShowStatus.DRAFT, NOW, show.startsAt(), page)).isEmpty();
        assertThatThrownBy(() -> service.search(null, null, null, show.startsAt(), NOW, page))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.search(null, null, null, NOW, null,
                PageRequest.of(0, 20, Sort.by("seats")))).isInstanceOf(ResponseStatusException.class);
    }

    private static CurrentUser user(UUID id, String role) {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "HS256").subject(id.toString()).build();
        return CurrentUser.from(new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
