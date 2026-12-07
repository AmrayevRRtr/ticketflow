package com.ticketflow.payment.persistence;

import com.ticketflow.payment.domain.PaymentStatus;
import com.ticketflow.payment.domain.StatusTotal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    @EntityGraph(attributePaths = "attempts")
    Optional<PaymentEntity> findWithAttemptsById(UUID id);

    @EntityGraph(attributePaths = "attempts")
    Optional<PaymentEntity> findWithAttemptsByBookingId(UUID bookingId);

    /** Step 1 of the paged search: one page of ids, filtered in the database. */
    @Query("""
            select p.id from PaymentEntity p
            where (:userId is null or p.userId = :userId)
              and (:status is null or p.status = :status)
              and p.createdAt >= :from and p.createdAt < :to
            """)
    Page<UUID> findIds(UUID userId, PaymentStatus status, Instant from, Instant to, Pageable pageable);

    /** Step 2: the payments of that page with their attempts in one query (no N+1). */
    @Query("select distinct p from PaymentEntity p left join fetch p.attempts where p.id in :ids")
    List<PaymentEntity> findWithAttempts(Collection<UUID> ids);

    @Query("""
            select new com.ticketflow.payment.domain.StatusTotal(p.status, p.currency, count(p), sum(p.amountMinor))
            from PaymentEntity p
            group by p.status, p.currency
            order by p.status, p.currency
            """)
    List<StatusTotal> totals();
}
