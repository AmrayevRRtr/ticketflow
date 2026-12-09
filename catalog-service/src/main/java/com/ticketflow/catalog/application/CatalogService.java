package com.ticketflow.catalog.application;

import com.ticketflow.catalog.domain.CatalogRuleException;
import com.ticketflow.catalog.domain.Money;
import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.catalog.domain.Show;
import com.ticketflow.catalog.domain.ShowStatus;
import com.ticketflow.common.error.ConflictException;
import com.ticketflow.common.error.ForbiddenException;
import com.ticketflow.common.error.NotFoundException;
import com.ticketflow.common.security.Audited;
import com.ticketflow.common.security.CurrentUser;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CatalogService {

    static final String SHOW_DETAILS_CACHE = "showDetails";

    private static final Set<String> SHOW_SORT_FIELDS = Set.of("id", "title", "city", "startsAt", "status");

    private final CatalogStore store;
    private final Clock clock;

    public CatalogService(CatalogStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<Show> search(String title, String city, ShowStatus status, Instant from, Instant to, Pageable pageable) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must be before or equal to to");
        }
        if (pageable.getSort().stream().anyMatch(order -> !SHOW_SORT_FIELDS.contains(order.getProperty()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported show sort field");
        }
        return store.findShows(title, city, status, from, to, pageable);
    }

    @Cacheable(cacheNames = SHOW_DETAILS_CACHE, sync = true)
    @Transactional(readOnly = true)
    public Show get(UUID id) {
        return loadShow(id);
    }

    @Transactional
    public Show create(String title, String city, Instant startsAt, CurrentUser user) {
        if (!user.hasRole("ADMIN") && !user.hasRole("ORGANISER")) {
            throw new ForbiddenException("Only organisers and admins can create shows");
        }
        return store.saveShow(Show.draft(user.userId(), title, city, startsAt));
    }

    @CacheEvict(cacheNames = SHOW_DETAILS_CACHE, key = "#id")
    @Transactional
    public Show update(UUID id, String title, String city, Instant startsAt, CurrentUser user) {
        return store.saveShow(ownedShow(id, user).update(title, city, startsAt));
    }

    @Transactional
    public List<Seat> generateSeats(UUID id, int rows, int seatsPerRow, Money price, CurrentUser user) {
        Show show = ownedShow(id, user);
        List<Seat> seats = withConflict(() -> show.generateSeats(store.hasSeats(id), rows, seatsPerRow, price));
        store.saveSeats(seats);
        return seats;
    }

    @Transactional(readOnly = true)
    public List<Seat> seats(UUID id, SeatStatus status) {
        loadShow(id);
        return store.findSeats(id, status);
    }

    @CacheEvict(cacheNames = SHOW_DETAILS_CACHE, key = "#id")
    @Transactional
    public Show publish(UUID id, CurrentUser user) {
        Show show = ownedShow(id, user);
        return store.saveShow(withConflict(() -> show.publish(store.hasSeats(id), clock.instant())));
    }

    @CacheEvict(cacheNames = SHOW_DETAILS_CACHE, key = "#id")
    @Audited("SHOW_DELETED")
    @Transactional
    public void delete(UUID id, CurrentUser user) {
        Show show = ownedShow(id, user);
        try {
            show.ensureDeletable(store.hasSeatStatus(id, SeatStatus.SOLD));
        } catch (CatalogRuleException exception) {
            throw new ConflictException(exception.getMessage());
        }
        store.deleteShow(id);
    }

    @Transactional(readOnly = true)
    public CatalogQuote quote(UUID showId, List<UUID> seatIds) {
        if (seatIds.isEmpty() || new HashSet<>(seatIds).size() != seatIds.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "seatIds must contain distinct seat IDs");
        }

        Show show = loadShow(showId);
        Map<UUID, Seat> seatsById = store.findSeatsByIds(showId, seatIds).stream()
                .collect(Collectors.toMap(Seat::id, Function.identity()));
        List<Seat> seats = seatIds.stream().map(id -> requireSeat(seatsById, id, showId)).toList();
        Money total = withConflict(() -> seats.stream().map(Seat::price).reduce(Money::plus).orElseThrow());
        return new CatalogQuote(showId, show.status(), show.startsAt(), total.currency(), total.amountMinor(), seats);
    }

    private Show loadShow(UUID id) {
        return store.findShow(id).orElseThrow(() -> showNotFound(id));
    }

    private Show ownedShow(UUID id, CurrentUser user) {
        Show show = store.lockShow(id).orElseThrow(() -> showNotFound(id));
        if (!user.hasRole("ADMIN") && !(user.hasRole("ORGANISER") && show.ownerId().equals(user.userId()))) {
            throw new ForbiddenException("Only the owning organiser or an admin can manage this show");
        }
        return show;
    }

    private static Seat requireSeat(Map<UUID, Seat> seats, UUID id, UUID showId) {
        Seat seat = seats.get(id);
        if (seat == null) {
            throw new NotFoundException("Seat " + id + " was not found in show " + showId);
        }
        return seat;
    }

    private static NotFoundException showNotFound(UUID id) {
        return new NotFoundException("Show " + id + " was not found");
    }

    private static <T> T withConflict(Supplier<T> action) {
        try {
            return action.get();
        } catch (CatalogRuleException exception) {
            throw new ConflictException(exception.getMessage());
        }
    }
}
