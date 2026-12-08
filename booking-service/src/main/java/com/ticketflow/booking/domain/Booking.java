package com.ticketflow.booking.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The Booking aggregate: a user's seats for one show. All status changes go through the methods
 * below, which enforce the transitions of {@link BookingStatus} and the cancel rule.
 */
public class Booking {

    public static final int MAX_SEATS = 6;

    private final UUID id;
    private final UUID userId;
    private final UUID showId;
    private final Instant showStartsAt;
    private final List<BookingItem> items;
    private final Money total;
    private final Instant createdAt;
    private BookingStatus status;
    private CancelReason cancelReason;
    private boolean refundEligible;
    private Instant updatedAt;

    /** Rebuilds a stored booking; new bookings use {@link #create}. */
    public Booking(UUID id, UUID userId, UUID showId, Instant showStartsAt, List<BookingItem> items, Money total,
                   BookingStatus status, CancelReason cancelReason, boolean refundEligible, Instant createdAt,
                   Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.showId = Objects.requireNonNull(showId, "showId");
        this.showStartsAt = Objects.requireNonNull(showStartsAt, "showStartsAt");
        this.items = List.copyOf(items);
        this.total = Objects.requireNonNull(total, "total");
        this.status = Objects.requireNonNull(status, "status");
        this.cancelReason = cancelReason;
        this.refundEligible = refundEligible;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    /**
     * A new PENDING booking: 1 to 6 seats, no seat twice, one currency, a show that has not started.
     * The total is the sum of the seat prices.
     */
    public static Booking create(UUID userId, UUID showId, Instant showStartsAt, List<BookingItem> items, Instant now) {
        if (!now.isBefore(showStartsAt)) {
            throw new BookingRuleException("The show has already started");
        }
        if (items.isEmpty() || items.size() > MAX_SEATS) {
            throw new BookingRuleException("A booking has 1 to " + MAX_SEATS + " seats");
        }
        var seen = new HashSet<UUID>();
        for (BookingItem item : items) {
            if (!seen.add(item.seatId())) {
                throw new BookingRuleException("Seat " + item.seatId() + " is booked twice");
            }
        }
        Money total = Money.zero(items.getFirst().price().currency());
        for (BookingItem item : items) {
            if (!item.price().currency().equals(total.currency())) {
                throw new BookingRuleException("All seats of a booking must have the same currency");
            }
            total = total.plus(item.price());
        }
        return new Booking(UUID.randomUUID(), userId, showId, showStartsAt, items, total,
                BookingStatus.PENDING, null, false, now, now);
    }

    /** Payment succeeded: PENDING -> CONFIRMED. */
    public void confirm(Instant now) {
        moveTo(BookingStatus.CONFIRMED, now);
    }

    /** Catalog could not hold the seats: PENDING -> REJECTED. */
    public void reject(Instant now) {
        moveTo(BookingStatus.REJECTED, now);
    }

    /** Payment failed (compensation): PENDING -> CANCELLED with reason PAYMENT_FAILED. Nothing was paid, so no refund. */
    public void cancelAfterPaymentFailure(Instant now) {
        moveTo(BookingStatus.CANCELLED, now);
        cancelReason = CancelReason.PAYMENT_FAILED;
        refundEligible = false;
    }

    /**
     * The owner (or ADMIN) cancels: only a CONFIRMED booking and only before the show starts.
     * The seats are always released; the money is refunded only if the show starts in at least
     * refundWindow from now (exactly the window still counts). Returns that refund decision.
     */
    public boolean cancelByUser(Instant now, Duration refundWindow) {
        if (refundWindow.isNegative()) {
            throw new IllegalArgumentException("The refund window cannot be negative");
        }
        if (status != BookingStatus.CONFIRMED) {
            throw new BookingRuleException("Only a CONFIRMED booking can be cancelled, this one is " + status);
        }
        if (!now.isBefore(showStartsAt)) {
            throw new BookingRuleException("The show has already started");
        }
        moveTo(BookingStatus.CANCELLED, now);
        cancelReason = CancelReason.USER_REQUEST;
        refundEligible = !showStartsAt.isBefore(now.plus(refundWindow));
        return refundEligible;
    }

    public boolean isOwnedBy(UUID user) {
        return userId.equals(user);
    }

    public List<UUID> seatIds() {
        return items.stream().map(BookingItem::seatId).toList();
    }

    private void moveTo(BookingStatus next, Instant now) {
        if (!status.canMoveTo(next)) {
            throw new BookingRuleException("Booking " + id + " cannot move from " + status + " to " + next);
        }
        status = next;
        updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getShowId() {
        return showId;
    }

    public Instant getShowStartsAt() {
        return showStartsAt;
    }

    public List<BookingItem> getItems() {
        return items;
    }

    public Money getTotal() {
        return total;
    }

    public BookingStatus getStatus() {
        return status;
    }

    public CancelReason getCancelReason() {
        return cancelReason;
    }

    /** True only for a user cancellation early enough for a refund; false in every other case. */
    public boolean isRefundEligible() {
        return refundEligible;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
