package com.ticketflow.catalog.persistence;

import com.ticketflow.catalog.application.CatalogStore;
import com.ticketflow.catalog.application.SeatHoldService.HoldResponse;
import com.ticketflow.catalog.application.SeatHoldService.Outcome;
import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.catalog.domain.Show;
import com.ticketflow.catalog.domain.ShowStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JpaCatalogStore implements CatalogStore {

    private final ShowRepository shows;
    private final SeatRepository seats;
    private final CatalogEntityMapper mapper;
    private final EntityManager entityManager;
    private final JdbcTemplate jdbc;

    JpaCatalogStore(ShowRepository shows, SeatRepository seats, CatalogEntityMapper mapper,
                    EntityManager entityManager, JdbcTemplate jdbc) {
        this.shows = shows;
        this.seats = seats;
        this.mapper = mapper;
        this.entityManager = entityManager;
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Show> findShow(UUID id) {
        return shows.findById(id).map(mapper::toDomain);
    }

    @Override
    public Optional<Show> lockShow(UUID id) {
        return shows.lockById(id).map(mapper::toDomain);
    }

    @Override
    public Page<Show> findShows(String title, String city, ShowStatus status, Instant from, Instant to, Pageable pageable) {
        Specification<ShowEntity> filters = (show, query, criteria) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (title != null && !title.isBlank()) {
                predicates.add(criteria.like(criteria.lower(show.get("title")), contains(title), '\\'));
            }
            if (city != null && !city.isBlank()) {
                predicates.add(criteria.equal(criteria.lower(show.get("city")), city.strip().toLowerCase(Locale.ROOT)));
            }
            if (status != null) {
                predicates.add(criteria.equal(show.get("status"), status));
            }
            if (from != null) {
                predicates.add(criteria.greaterThanOrEqualTo(show.get("startsAt"), from));
            }
            if (to != null) {
                predicates.add(criteria.lessThan(show.get("startsAt"), to));
            }
            return criteria.and(predicates.toArray(Predicate[]::new));
        };
        return shows.findAll(filters, pageable).map(mapper::toDomain);
    }

    @Override
    public Show saveShow(Show show) {
        Optional<ShowEntity> existing = shows.findById(show.id());
        if (existing.isPresent()) {
            ShowEntity entity = existing.get();
            mapper.updateShow(show, entity);
            return mapper.toDomain(entity);
        }

        entityManager.persist(mapper.toEntity(show));
        return show;
    }

    @Override
    public void deleteShow(UUID id) {
        shows.deleteById(id);
    }

    @Override
    public List<Seat> findSeats(UUID showId, SeatStatus status) {
        List<SeatEntity> entities = status == null ? seats.findByShowIdOrderByRowNumberAscSeatNumberAsc(showId)
                : seats.findByShowIdAndStatusOrderByRowNumberAscSeatNumberAsc(showId, status);
        return entities.stream().map(mapper::toDomain).toList();
    }

    @Override
    public List<Seat> findSeatsByIds(UUID showId, Collection<UUID> seatIds) {
        if (seatIds.isEmpty()) {
            return List.of();
        }
        return seats.findByShowIdAndIdIn(showId, seatIds).stream().map(mapper::toDomain).toList();
    }

    @Override
    public boolean hasSeats(UUID showId) {
        return seats.existsByShowId(showId);
    }

    @Override
    public boolean hasSeatStatus(UUID showId, SeatStatus status) {
        return seats.existsByShowIdAndStatus(showId, status);
    }

    @Override
    public void saveSeats(List<Seat> changedSeats) {
        if (changedSeats.isEmpty()) {
            return;
        }

        List<UUID> ids = changedSeats.stream().map(Seat::id).toList();
        Map<UUID, SeatEntity> existing = seats.findAllById(ids).stream()
                .collect(Collectors.toMap(SeatEntity::getId, Function.identity()));
        for (Seat seat : changedSeats) {
            SeatEntity entity = existing.get(seat.id());
            if (entity == null) {
                ShowEntity show = entityManager.getReference(ShowEntity.class, seat.showId());
                entityManager.persist(mapper.toEntity(seat, show));
            } else {
                // Hibernate checks the original version when it flushes the managed entity.
                mapper.updateSeat(seat, entity);
            }
        }
    }

    @Override
    public void recordHoldResponse(UUID messageId, String consumer, HoldResponse response) {
        jdbc.update("""
                update processed_messages set hold_outcome = ?, hold_occurred_at = ?
                where message_id = ? and consumer = ?
                """, response.outcome().name(), Timestamp.from(response.occurredAt()), messageId, consumer);
    }

    @Override
    public Optional<HoldResponse> findPendingHoldResponse(UUID messageId, String consumer) {
        return jdbc.query("""
                select hold_outcome, hold_occurred_at from processed_messages
                where message_id = ? and consumer = ? and hold_outcome is not null and hold_published_at is null
                """, (row, index) -> new HoldResponse(Outcome.valueOf(row.getString("hold_outcome")),
                row.getTimestamp("hold_occurred_at").toInstant()), messageId, consumer).stream().findFirst();
    }

    @Override
    public void markHoldPublished(UUID messageId, String consumer) {
        jdbc.update("""
                update processed_messages set hold_published_at = now()
                where message_id = ? and consumer = ? and hold_outcome is not null and hold_published_at is null
                """, messageId, consumer);
    }

    private static String contains(String value) {
        String escaped = value.strip().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
