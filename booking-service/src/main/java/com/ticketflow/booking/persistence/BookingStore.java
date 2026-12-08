package com.ticketflow.booking.persistence;

import com.ticketflow.booking.domain.Booking;
import com.ticketflow.booking.domain.BookingStatus;
import com.ticketflow.booking.domain.BookingSummary;
import com.ticketflow.booking.domain.StatusCount;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

/** The only public entry of the persistence package: it takes and returns domain objects, never entities. */
@Repository
public class BookingStore {

    private final BookingRepository bookings;
    private final BookingEntityMapper mapper;

    BookingStore(BookingRepository bookings, BookingEntityMapper mapper) {
        this.bookings = bookings;
        this.mapper = mapper;
    }

    public void insert(Booking booking) {
        bookings.saveAndFlush(mapper.toEntity(booking));
    }

    /**
     * Saves a changed status. The entity keeps the version it was loaded with, so if another
     * transaction changed the row in the meantime the flush fails with an optimistic-lock error.
     */
    public void update(Booking booking) {
        BookingEntity entity = bookings.findById(booking.getId()).orElseThrow();
        mapper.updateEntity(booking, entity);
        bookings.flush();
    }

    public Optional<Booking> findById(UUID id) {
        return bookings.findWithItemsById(id).map(mapper::toDomain);
    }

    /** A null userId, status or showId means "any". */
    public Page<BookingSummary> search(UUID userId, BookingStatus status, UUID showId, Instant from, Instant to,
                                       Pageable pageable) {
        return bookings.search(userId, status, showId, from, to, pageable);
    }

    public List<StatusCount> countByStatus() {
        return bookings.countByStatus();
    }
}
