package com.ticketflow.payment.messaging;

import com.ticketflow.common.event.BookingCancelled;
import com.ticketflow.common.event.BookingEvent;
import com.ticketflow.common.event.InventoryEvent;
import com.ticketflow.common.event.SeatsHeld;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.kafka.EventPublisher;
import com.ticketflow.payment.application.PaymentService;
import com.ticketflow.payment.domain.Payment;
import com.ticketflow.payment.domain.PaymentStatus;
import java.util.concurrent.ExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka entry point of payment-service (the messaging counterpart of the web package).
 * SeatsHeld: charge and publish PaymentSucceeded or PaymentFailed (key = bookingId).
 * BookingCancelled: refund a SUCCEEDED payment when refundEligible is true. Other events are ignored.
 * An exception makes the shared error handler retry 3 times and then send the record to the DLT.
 */
@Component
public class PaymentEventListener {

    static final String GROUP = "payment-service";
    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentEventListener.class);

    private final PaymentService payments;
    private final EventPublisher publisher;
    private final PaymentEventMapper mapper;

    public PaymentEventListener(PaymentService payments, EventPublisher publisher, PaymentEventMapper mapper) {
        this.payments = payments;
        this.publisher = publisher;
        this.mapper = mapper;
    }

    @KafkaListener(topics = Topics.INVENTORY_EVENTS, groupId = GROUP)
    public void onInventoryEvent(InventoryEvent event) throws ExecutionException, InterruptedException {
        if (!(event instanceof SeatsHeld seatsHeld)) {
            LOGGER.debug("Ignoring {} for booking {}", event.getClass().getSimpleName(), event.bookingId());
            return;
        }
        // The charge commits first. If publishing fails, the retry finds the stored payment and publishes again.
        Payment payment = payments.charge(seatsHeld.messageId(), mapper.toCommand(seatsHeld));
        var result = payment.getStatus() == PaymentStatus.SUCCEEDED
                ? mapper.toSucceeded(payment) : mapper.toFailed(payment);
        publisher.publish(result).get();
        LOGGER.info("Booking {} charged: {} after {} attempt(s)",
                payment.getBookingId(), payment.getStatus(), payment.getAttempts().size());
    }

    @KafkaListener(topics = Topics.BOOKING_EVENTS, groupId = GROUP)
    public void onBookingEvent(BookingEvent event) {
        if (event instanceof BookingCancelled cancelled) {
            payments.refundCancelledBooking(cancelled.messageId(), cancelled.bookingId(),
                    "Booking cancelled: " + cancelled.reason(), cancelled.refundEligible());
        }
    }
}
