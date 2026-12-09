package com.ticketflow.catalog.application;

import com.ticketflow.catalog.application.SeatHoldService.HoldResponse;
import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.catalog.domain.Show;
import com.ticketflow.catalog.domain.ShowStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface CatalogStore {

    Optional<Show> findShow(UUID id);

    Optional<Show> lockShow(UUID id);

    Page<Show> findShows(String title, String city, ShowStatus status, Instant from, Instant to, Pageable pageable);

    Show saveShow(Show show);

    void deleteShow(UUID id);

    List<Seat> findSeats(UUID showId, SeatStatus status);

    List<Seat> findSeatsByIds(UUID showId, Collection<UUID> seatIds);

    boolean hasSeats(UUID showId);

    boolean hasSeatStatus(UUID showId, SeatStatus status);

    void saveSeats(List<Seat> seats);

    void recordHoldResponse(UUID messageId, String consumer, HoldResponse response);

    Optional<HoldResponse> findPendingHoldResponse(UUID messageId, String consumer);

    void markHoldPublished(UUID messageId, String consumer);
}
