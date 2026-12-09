package com.ticketflow.payment.application;

import com.ticketflow.common.error.ConflictException;
import com.ticketflow.common.error.ForbiddenException;
import com.ticketflow.common.error.NotFoundException;
import com.ticketflow.common.kafka.IdempotentHandler;
import com.ticketflow.common.security.Audited;
import com.ticketflow.common.security.CurrentUser;
import com.ticketflow.payment.domain.ChargeRequest;
import com.ticketflow.payment.domain.ChargeResult;
import com.ticketflow.payment.domain.Payment;
import com.ticketflow.payment.domain.PaymentAttempt;
import com.ticketflow.payment.domain.PaymentProvider;
import com.ticketflow.payment.domain.PaymentRuleException;
import com.ticketflow.payment.domain.PaymentStatus;
import com.ticketflow.payment.domain.StatusTotal;
import com.ticketflow.payment.persistence.PaymentStore;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Payment use cases: charge a booking, read with ownership checks, refund and statistics. */
@Service
public class PaymentService {

    static final Instant SEARCH_START = Instant.EPOCH;
    static final Instant SEARCH_END = Instant.parse("9999-12-31T00:00:00Z");
    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentService.class);

    /** Consumer name in processed_messages; the same as the Kafka consumer group. */
    static final String CONSUMER = "payment-service";

    private final PaymentStore store;
    private final PaymentProvider provider;
    private final PaymentMetrics metrics;
    private final IdempotentHandler idempotency;
    private final Clock clock;

    public PaymentService(PaymentStore store, PaymentProvider provider, PaymentMetrics metrics,
                          IdempotentHandler idempotency, Clock clock) {
        this.store = store;
        this.provider = provider;
        this.metrics = metrics;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    /**
     * Charges a booking for the SeatsHeld message messageId, with up to 3 attempts, and stores the
     * payment with every attempt. A message that was already processed is skipped, and a booking
     * that already has a payment is not charged again. Either way the stored payment is returned,
     * so the caller can publish its result again (needed when the first publish failed).
     */
    @Transactional
    public Payment charge(UUID messageId, ChargeCommand command) {
        idempotency.runOnce(messageId, CONSUMER, () -> chargeOnce(command));
        return store.findByBookingId(command.bookingId()).orElseThrow();
    }

    private void chargeOnce(ChargeCommand command) {
        var existing = store.findByBookingId(command.bookingId());
        if (existing.isPresent()) {
            LOGGER.info("Booking {} already has payment {}", command.bookingId(), existing.get().getId());
            return;
        }
        Payment payment = Payment.create(command.bookingId(), command.userId(), command.amount(), clock.instant());
        while (payment.needsAnotherAttempt()) {
            int attemptNumber = payment.getAttempts().size() + 1;
            ChargeResult result = provider.charge(
                    new ChargeRequest(payment.getId(), payment.getAmount(), command.paymentToken(), attemptNumber));
            payment.recordAttempt(result.approved(), result.failureReason(), clock.instant());
            LOGGER.info("Payment {} attempt {} approved={} reason={}",
                    payment.getId(), attemptNumber, result.approved(), result.failureReason());
        }
        store.insert(payment);
        metrics.processed(payment.getStatus());
    }

    @Transactional(readOnly = true)
    public Payment get(UUID id, CurrentUser actor) {
        return visibleTo(actor, store.findById(id).orElseThrow(() -> notFound("Payment " + id)));
    }

    @Transactional(readOnly = true)
    public Payment getByBooking(UUID bookingId, CurrentUser actor) {
        return visibleTo(actor, store.findByBookingId(bookingId)
                .orElseThrow(() -> notFound("Payment for booking " + bookingId)));
    }

    @Transactional(readOnly = true)
    public List<PaymentAttempt> attempts(UUID id, CurrentUser actor) {
        return get(id, actor).getAttempts();
    }

    /** ADMIN sees every payment, everybody else only their own. */
    @Transactional(readOnly = true)
    public Page<Payment> search(CurrentUser actor, PaymentStatus status, Instant from, Instant to, Pageable pageable) {
        UUID owner = actor.hasRole("ADMIN") ? null : actor.userId();
        return store.search(owner, status, from == null ? SEARCH_START : from, to == null ? SEARCH_END : to, pageable);
    }

    @Audited("PAYMENT_REFUNDED")
    @Transactional
    public Payment refund(UUID id, String reason) {
        Payment payment = store.findById(id).orElseThrow(() -> notFound("Payment " + id));
        try {
            payment.refund(reason, clock.instant());
        } catch (PaymentRuleException exception) {
            throw new ConflictException(exception.getMessage());
        }
        store.update(payment);
        metrics.processed(PaymentStatus.REFUNDED);
        return payment;
    }

    /**
     * Refund triggered by the BookingCancelled message messageId (contract v1.5). booking-service
     * decides refundEligible: true only when the show starts in at least REFUND_WINDOW_HOURS.
     * The whole payment is refunded only when the cancel is eligible and the payment is SUCCEEDED;
     * everything else is ignored and logged. A processed message is skipped, and the status check
     * is the second line of defence, so a repeated cancel refunds once. Not @Audited: the person's
     * action is the booking cancel, audited by booking-service with the same correlation id.
     */
    @Transactional
    public void refundCancelledBooking(UUID messageId, UUID bookingId, String reason, boolean refundEligible) {
        idempotency.runOnce(messageId, CONSUMER, () -> refundOnce(bookingId, reason, refundEligible));
    }

    private void refundOnce(UUID bookingId, String reason, boolean refundEligible) {
        if (!refundEligible) {
            LOGGER.info("Booking {} cancelled ({}) without refund: not eligible, payment stays as it is",
                    bookingId, reason);
            return;
        }
        Optional<Payment> found = store.findByBookingId(bookingId);
        if (found.isEmpty() || found.get().getStatus() != PaymentStatus.SUCCEEDED) {
            LOGGER.info("Booking {} cancelled; no succeeded payment to refund ({})", bookingId,
                    found.map(payment -> payment.getStatus().name()).orElse("no payment"));
            return;
        }
        Payment payment = found.get();
        payment.refund(reason, clock.instant());
        store.update(payment);
        metrics.processed(PaymentStatus.REFUNDED);
        LOGGER.info("Payment {} refunded for cancelled booking {}", payment.getId(), bookingId);
    }

    @Transactional(readOnly = true)
    public List<StatusTotal> stats() {
        return store.totals();
    }

    private static Payment visibleTo(CurrentUser actor, Payment payment) {
        if (!actor.ownsOrAdmin(payment.getUserId())) {
            throw new ForbiddenException("This payment belongs to another user");
        }
        return payment;
    }

    private static NotFoundException notFound(String what) {
        return new NotFoundException(what + " was not found");
    }
}
