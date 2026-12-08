package com.ticketflow.booking.persistence;

import com.ticketflow.booking.domain.BookingStatus;
import com.ticketflow.booking.domain.BookingSummary;
import com.ticketflow.booking.domain.StatusCount;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface BookingRepository extends JpaRepository<BookingEntity, UUID> {

    /** The booking and its items in one query (left join). */
    @EntityGraph(attributePaths = "items")
    Optional<BookingEntity> findWithItemsById(UUID id);

    /**
     * The list endpoint: a projection straight into BookingSummary, without items, so a page is one
     * select plus one count, never one query per booking (no N+1). A null filter means "any".
     */
    @Query(value = """
            select new com.ticketflow.booking.domain.BookingSummary(
                b.id, b.userId, b.showId, b.status, b.totalMinor, b.currency, b.showStartsAt, b.createdAt)
            from BookingEntity b
            where (:userId is null or b.userId = :userId)
              and (:status is null or b.status = :status)
              and (:showId is null or b.showId = :showId)
              and b.createdAt >= :from and b.createdAt < :to
            """, countQuery = """
            select count(b) from BookingEntity b
            where (:userId is null or b.userId = :userId)
              and (:status is null or b.status = :status)
              and (:showId is null or b.showId = :showId)
              and b.createdAt >= :from and b.createdAt < :to
            """)
    Page<BookingSummary> search(UUID userId, BookingStatus status, UUID showId, Instant from, Instant to,
                                Pageable pageable);

    @Query("""
            select new com.ticketflow.booking.domain.StatusCount(b.status, count(b))
            from BookingEntity b group by b.status
            """)
    List<StatusCount> countByStatus();
}
