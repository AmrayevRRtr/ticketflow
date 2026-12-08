package com.ticketflow.catalog.application;

import static com.ticketflow.catalog.application.SeatHoldService.Outcome.CONFLICT;
import static com.ticketflow.catalog.application.SeatHoldService.Outcome.HELD;
import static com.ticketflow.catalog.application.SeatHoldService.Outcome.SEAT_UNAVAILABLE;
import static com.ticketflow.catalog.application.SeatHoldService.Outcome.SHOW_NOT_PUBLISHED;

import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.catalog.domain.ShowStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SeatHoldService {

    public enum Outcome {
        HELD, SEAT_UNAVAILABLE, SHOW_NOT_PUBLISHED, CONFLICT
    }

    private final CatalogStore catalog;
    private final TransactionTemplate transactions;
    private final Counter seatsHeld;

    public SeatHoldService(CatalogStore catalog, PlatformTransactionManager transactionManager,
                           MeterRegistry metrics) {
        this.catalog = catalog;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.seatsHeld = Counter.builder("seats.held")
                .description("Seats successfully held for bookings")
                .register(metrics);
    }

    /** Returns the result after all holds have committed or the transaction has rolled back. */
    public Outcome hold(UUID bookingId, UUID showId, List<UUID> seatIds) {
        HoldResult result;
        try {
            result = transactions.execute(status -> holdInTransaction(bookingId, showId, seatIds));
        } catch (OptimisticLockingFailureException conflict) {
            return CONFLICT;
        }
        if (result.newlyHeld() > 0) {
            seatsHeld.increment(result.newlyHeld());
        }
        return result.outcome();
    }

    private HoldResult holdInTransaction(UUID bookingId, UUID showId, List<UUID> seatIds) {
        boolean published = catalog.findShow(showId).map(show -> show.status() == ShowStatus.PUBLISHED).orElse(false);
        if (!published) {
            return new HoldResult(SHOW_NOT_PUBLISHED, 0);
        }
        if (seatIds.isEmpty() || new HashSet<>(seatIds).size() != seatIds.size()) {
            return new HoldResult(SEAT_UNAVAILABLE, 0);
        }

        List<Seat> seats = catalog.findSeatsByIds(showId, seatIds);
        if (seats.size() != seatIds.size()) {
            return new HoldResult(SEAT_UNAVAILABLE, 0);
        }
        if (seats.stream().allMatch(seat -> seat.status() == SeatStatus.HELD && bookingId.equals(seat.bookingId()))) {
            // A delivery may be repeated after the holds committed and before the response was published.
            return new HoldResult(HELD, 0);
        }
        if (seats.stream().anyMatch(seat -> seat.status() != SeatStatus.AVAILABLE)) {
            return new HoldResult(SEAT_UNAVAILABLE, 0);
        }

        catalog.saveSeats(seats.stream().map(seat -> seat.hold(bookingId)).toList());
        return new HoldResult(HELD, seats.size());
    }

    private record HoldResult(Outcome outcome, int newlyHeld) {
    }
}
