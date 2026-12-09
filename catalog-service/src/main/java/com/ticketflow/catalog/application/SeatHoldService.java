package com.ticketflow.catalog.application;

import static com.ticketflow.catalog.application.SeatHoldService.Outcome.CONFLICT;
import static com.ticketflow.catalog.application.SeatHoldService.Outcome.HELD;
import static com.ticketflow.catalog.application.SeatHoldService.Outcome.SEAT_UNAVAILABLE;
import static com.ticketflow.catalog.application.SeatHoldService.Outcome.SHOW_NOT_PUBLISHED;

import com.ticketflow.catalog.domain.Seat;
import com.ticketflow.catalog.domain.SeatStatus;
import com.ticketflow.catalog.domain.ShowStatus;
import com.ticketflow.common.event.BookingCancelled;
import com.ticketflow.common.event.BookingConfirmed;
import com.ticketflow.common.event.BookingCreated;
import com.ticketflow.common.kafka.IdempotentHandler;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SeatHoldService {

    public static final String CONSUMER = "catalog-service";

    private static final Logger LOGGER = LoggerFactory.getLogger(SeatHoldService.class);

    public enum Outcome {
        HELD, SEAT_UNAVAILABLE, SHOW_NOT_PUBLISHED, CONFLICT
    }

    public record HoldResponse(Outcome outcome, Instant occurredAt) {
    }

    private final CatalogStore catalog;
    private final IdempotentHandler idempotency;
    private final TransactionTemplate transactions;
    private final Counter seatsHeld;
    private final Clock clock;

    public SeatHoldService(CatalogStore catalog, IdempotentHandler idempotency,
                           PlatformTransactionManager transactionManager, MeterRegistry metrics, Clock clock) {
        this.catalog = catalog;
        this.idempotency = idempotency;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.seatsHeld = Counter.builder("seats.held")
                .description("Seats successfully held for bookings")
                .register(metrics);
        this.clock = clock;
    }

    /** A seat update, its processed-message marker and the pending reply commit together. */
    public Optional<HoldResponse> hold(BookingCreated event) {
        try {
            return transactions.execute(status -> processHold(event, () -> holdSeats(event)));
        } catch (OptimisticLockingFailureException collision) {
            // The losing transaction has rolled back. Record its reply in a new transaction.
            return transactions.execute(status -> processHold(event, () -> rejection(CONFLICT)));
        }
    }

    @Transactional
    public void markHoldPublished(UUID messageId) {
        catalog.markHoldPublished(messageId, CONSUMER);
    }

    @Transactional
    public void confirm(BookingConfirmed event) {
        idempotency.runOnce(event.messageId(), CONSUMER,
                () -> changeSeats(event.bookingId(), event.showId(), event.seatIds(), SeatStatus.HELD, Seat::sell));
    }

    @Transactional
    public void cancel(BookingCancelled event) {
        idempotency.runOnce(event.messageId(), CONSUMER, () -> {
            switch (event.reason()) {
                case PAYMENT_FAILED -> changeSeats(event.bookingId(), event.showId(), event.seatIds(),
                        SeatStatus.HELD, Seat::release);
                case USER_REQUEST -> changeSeats(event.bookingId(), event.showId(), event.seatIds(),
                        SeatStatus.SOLD, Seat::releaseSold);
            }
        });
    }

    private Optional<HoldResponse> processHold(BookingCreated event, Supplier<Optional<HoldResult>> action) {
        idempotency.runOnce(event.messageId(), CONSUMER, () -> action.get().ifPresent(result -> {
            catalog.recordHoldResponse(event.messageId(), CONSUMER, new HoldResponse(result.outcome(), clock.instant()));
            if (result.newlyHeld() > 0) {
                countSeatsAfterCommit(result.newlyHeld());
            }
        }));
        return catalog.findPendingHoldResponse(event.messageId(), CONSUMER);
    }

    private Optional<HoldResult> holdSeats(BookingCreated event) {
        boolean published = catalog.findShow(event.showId())
                .map(show -> show.status() == ShowStatus.PUBLISHED).orElse(false);
        if (!published) {
            return rejection(SHOW_NOT_PUBLISHED);
        }
        if (!hasDistinctSeats(event.seatIds())) {
            return rejection(SEAT_UNAVAILABLE);
        }

        List<Seat> seats = catalog.findSeatsByIds(event.showId(), event.seatIds());
        if (seats.size() != event.seatIds().size()) {
            return rejection(SEAT_UNAVAILABLE);
        }
        if (seats.stream().allMatch(seat -> event.bookingId().equals(seat.bookingId()))) {
            LOGGER.info("Ignoring hold for booking {} because the seats already belong to it", event.bookingId());
            return Optional.empty();
        }
        if (seats.stream().anyMatch(seat -> seat.status() != SeatStatus.AVAILABLE)) {
            return rejection(SEAT_UNAVAILABLE);
        }

        catalog.saveSeats(seats.stream().map(seat -> seat.hold(event.bookingId())).toList());
        return Optional.of(new HoldResult(HELD, seats.size()));
    }

    private void changeSeats(UUID bookingId, UUID showId, List<UUID> seatIds, SeatStatus expected,
                             BiFunction<Seat, UUID, Seat> transition) {
        // Serialize changes with user deletion, which checks for sold seats under the same lock.
        if (!hasDistinctSeats(seatIds) || catalog.lockShow(showId).isEmpty()) {
            LOGGER.info("Ignoring seat transition for booking {} with missing show or invalid seat IDs", bookingId);
            return;
        }
        List<Seat> seats = catalog.findSeatsByIds(showId, seatIds);
        if (seats.size() != seatIds.size()
                || seats.stream().anyMatch(seat -> seat.status() != expected || !bookingId.equals(seat.bookingId()))) {
            LOGGER.info("Ignoring seat transition for booking {} without all seats in state {}", bookingId, expected);
            return;
        }
        catalog.saveSeats(seats.stream().map(seat -> transition.apply(seat, bookingId)).toList());
    }

    private void countSeatsAfterCommit(int count) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                seatsHeld.increment(count);
            }
        });
    }

    private static boolean hasDistinctSeats(List<UUID> seatIds) {
        return !seatIds.isEmpty() && new HashSet<>(seatIds).size() == seatIds.size();
    }

    private static Optional<HoldResult> rejection(Outcome outcome) {
        return Optional.of(new HoldResult(outcome, 0));
    }

    private record HoldResult(Outcome outcome, int newlyHeld) {
    }
}
