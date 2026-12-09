package com.ticketflow.booking.application;

import com.ticketflow.booking.domain.Booking;
import com.ticketflow.booking.domain.BookingItem;
import com.ticketflow.booking.domain.BookingRuleException;
import com.ticketflow.booking.domain.BookingStatus;
import com.ticketflow.booking.domain.BookingSummary;
import com.ticketflow.booking.domain.Money;
import com.ticketflow.booking.domain.StatusCount;
import com.ticketflow.booking.persistence.BookingStore;
import com.ticketflow.common.error.ConflictException;
import com.ticketflow.common.error.ForbiddenException;
import com.ticketflow.common.error.NotFoundException;
import com.ticketflow.common.kafka.IdempotentHandler;
import com.ticketflow.common.security.Audited;
import com.ticketflow.common.security.CurrentUser;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Booking use cases. Transactions start here; rules live in the Booking aggregate. */
@Service
public class BookingService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BookingService.class);
    static final Instant SEARCH_START = Instant.EPOCH;
    static final Instant SEARCH_END = Instant.parse("9999-12-31T00:00:00Z");
    /** Name of this service in processed_messages (same as its Kafka consumer group). */
    public static final String CONSUMER = "booking-service";

    private final BookingStore store;
    private final CatalogGateway catalog;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final BookingProperties properties;
    private final IdempotentHandler idempotency;
    private final Counter bookingsCreated;

    public BookingService(BookingStore store, CatalogGateway catalog, ApplicationEventPublisher events, Clock clock,
                          BookingProperties properties, IdempotentHandler idempotency, MeterRegistry meterRegistry) {
        this.store = store;
        this.catalog = catalog;
        this.events = events;
        this.clock = clock;
        this.properties = properties;
        this.idempotency = idempotency;
        this.bookingsCreated = Counter.builder("bookings.created")
                .description("Bookings created (status PENDING)")
                .register(meterRegistry);
    }

    /**
     * Asks catalog for a quote, stores a PENDING booking and raises BookingCreated, which is sent
     * to Kafka after the commit. 409 if the show is not PUBLISHED or a seat is not AVAILABLE.
     */
    @Transactional
    public Booking create(CreateBookingCommand command, CurrentUser actor) {
        ShowQuote quote = catalog.quote(command.showId(), command.seatIds());
        if (!ShowQuote.PUBLISHED.equals(quote.status())) {
            throw new ConflictException("Show " + command.showId() + " is not PUBLISHED");
        }
        Instant now = clock.instant();
        Booking booking;
        try {
            booking = Booking.create(actor.userId(), command.showId(), quote.startsAt(),
                    items(command.seatIds(), quote), now);
        } catch (BookingRuleException exception) {
            throw new ConflictException(exception.getMessage());
        }
        store.insert(booking);
        events.publishEvent(BookingEvents.created(booking, command.paymentToken(), now));
        bookingsCreated.increment();
        return booking;
    }

    @Transactional(readOnly = true)
    public Booking get(UUID id, CurrentUser actor) {
        return visibleTo(actor, load(id));
    }

    @Transactional(readOnly = true)
    public List<BookingItem> items(UUID id, CurrentUser actor) {
        return get(id, actor).getItems();
    }

    /** ADMIN sees every booking, everybody else only their own. Null filters mean "any". */
    @Transactional(readOnly = true)
    public Page<BookingSummary> search(CurrentUser actor, BookingStatus status, UUID showId, Instant from, Instant to,
                                       Pageable pageable) {
        UUID owner = actor.hasRole("ADMIN") ? null : actor.userId();
        return store.search(owner, status, showId, from == null ? SEARCH_START : from,
                to == null ? SEARCH_END : to, pageable);
    }

    /**
     * The owner (or ADMIN) cancels a CONFIRMED booking before the show. Catalog always releases the
     * seats; payment refunds only if the booking says refundEligible (show at least the refund window away).
     */
    @Audited("BOOKING_CANCELLED")
    @Transactional
    public Booking cancel(UUID id, CurrentUser actor) {
        Booking booking = visibleTo(actor, load(id));
        Instant now = clock.instant();
        try {
            booking.cancelByUser(now, properties.refundWindow());
        } catch (BookingRuleException exception) {
            throw new ConflictException(exception.getMessage());
        }
        store.update(booking);
        events.publishEvent(BookingEvents.cancelled(booking, now));
        return booking;
    }

    /** PaymentSucceeded: PENDING -> CONFIRMED and BookingConfirmed (catalog marks the seats SOLD). */
    @Transactional
    public void confirmAfterPayment(UUID messageId, UUID bookingId) {
        idempotency.runOnce(messageId, CONSUMER, () -> confirm(bookingId));
    }

    private void confirm(UUID bookingId) {
        Booking booking = load(bookingId);
        if (ignoredBecauseNotPending(booking, "PaymentSucceeded")) {
            return;
        }
        Instant now = clock.instant();
        booking.confirm(now);
        store.update(booking);
        events.publishEvent(BookingEvents.confirmed(booking, now));
    }

    /** PaymentFailed (compensation): PENDING -> CANCELLED (PAYMENT_FAILED) and BookingCancelled (catalog releases). */
    @Transactional
    public void cancelAfterFailedPayment(UUID messageId, UUID bookingId) {
        idempotency.runOnce(messageId, CONSUMER, () -> cancelAfterPaymentFailure(bookingId));
    }

    private void cancelAfterPaymentFailure(UUID bookingId) {
        Booking booking = load(bookingId);
        if (ignoredBecauseNotPending(booking, "PaymentFailed")) {
            return;
        }
        Instant now = clock.instant();
        booking.cancelAfterPaymentFailure(now);
        store.update(booking);
        events.publishEvent(BookingEvents.cancelled(booking, now));
    }

    /** SeatsHoldRejected: PENDING -> REJECTED. Nothing was held or charged, so no event is needed. */
    @Transactional
    public void rejectAfterFailedHold(UUID messageId, UUID bookingId) {
        idempotency.runOnce(messageId, CONSUMER, () -> reject(bookingId));
    }

    private void reject(UUID bookingId) {
        Booking booking = load(bookingId);
        if (ignoredBecauseNotPending(booking, "SeatsHoldRejected")) {
            return;
        }
        booking.reject(clock.instant());
        store.update(booking);
    }

    /**
     * Second line of defence after processed_messages: saga events only move a PENDING booking. A
     * booking that already left PENDING means a different message about the same booking was
     * handled before, or this one arrived late: it is logged and ignored.
     */
    private static boolean ignoredBecauseNotPending(Booking booking, String eventName) {
        if (booking.getStatus() == BookingStatus.PENDING) {
            return false;
        }
        LOGGER.info("Ignoring {} for booking {}: it is already {}", eventName, booking.getId(), booking.getStatus());
        return true;
    }

    /** Counts per status, with 0 for statuses that have no bookings. */
    @Transactional(readOnly = true)
    public List<StatusCount> stats() {
        Map<BookingStatus, Long> counts = new EnumMap<>(BookingStatus.class);
        for (BookingStatus status : BookingStatus.values()) {
            counts.put(status, 0L);
        }
        store.countByStatus().forEach(count -> counts.put(count.status(), count.count()));
        return counts.entrySet().stream().map(entry -> new StatusCount(entry.getKey(), entry.getValue())).toList();
    }

    /** Builds the items in the requested order; every seat must be in the quote and AVAILABLE. */
    private static List<BookingItem> items(List<UUID> seatIds, ShowQuote quote) {
        Map<UUID, ShowQuote.SeatQuote> quoted = quote.seats().stream()
                .collect(Collectors.toMap(ShowQuote.SeatQuote::seatId, Function.identity(), (first, second) -> first));
        List<BookingItem> items = new ArrayList<>();
        for (UUID seatId : seatIds) {
            ShowQuote.SeatQuote seat = quoted.get(seatId);
            if (seat == null || !ShowQuote.AVAILABLE.equals(seat.status())) {
                throw new ConflictException("Seat " + seatId + " is not AVAILABLE");
            }
            items.add(new BookingItem(seatId, seat.label(), new Money(seat.priceMinor(), quote.currency())));
        }
        return items;
    }

    private Booking load(UUID id) {
        return store.findById(id).orElseThrow(() -> new NotFoundException("Booking " + id + " was not found"));
    }

    private static Booking visibleTo(CurrentUser actor, Booking booking) {
        if (!actor.ownsOrAdmin(booking.getUserId())) {
            throw new ForbiddenException("This booking belongs to another user");
        }
        return booking;
    }
}
