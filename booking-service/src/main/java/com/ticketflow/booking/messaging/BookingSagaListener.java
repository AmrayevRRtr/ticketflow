package com.ticketflow.booking.messaging;

import com.ticketflow.booking.application.BookingService;
import com.ticketflow.common.event.InventoryEvent;
import com.ticketflow.common.event.PaymentEvent;
import com.ticketflow.common.event.PaymentFailed;
import com.ticketflow.common.event.PaymentSucceeded;
import com.ticketflow.common.event.SeatsHeld;
import com.ticketflow.common.event.SeatsHoldRejected;
import com.ticketflow.common.event.Topics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka entry point of booking-service (the messaging counterpart of the web package): it turns
 * saga events into BookingService calls. Each call is one transaction that also records the
 * messageId, so a redelivered message is skipped; the events it raises go to the outbox in the
 * same transaction. An exception makes the shared error handler retry and then use the DLT.
 */
@Component
public class BookingSagaListener {

    static final String GROUP = BookingService.CONSUMER;
    private static final Logger LOGGER = LoggerFactory.getLogger(BookingSagaListener.class);

    private final BookingService bookings;

    public BookingSagaListener(BookingService bookings) {
        this.bookings = bookings;
    }

    @KafkaListener(topics = Topics.PAYMENT_EVENTS, groupId = GROUP)
    public void onPaymentEvent(PaymentEvent event) {
        switch (event) {
            case PaymentSucceeded succeeded -> bookings.confirmAfterPayment(succeeded.messageId(), succeeded.bookingId());
            case PaymentFailed failed -> {
                LOGGER.info("Payment for booking {} failed: {}", failed.bookingId(), failed.reason());
                bookings.cancelAfterFailedPayment(failed.messageId(), failed.bookingId());
            }
        }
    }

    @KafkaListener(topics = Topics.INVENTORY_EVENTS, groupId = GROUP)
    public void onInventoryEvent(InventoryEvent event) {
        switch (event) {
            case SeatsHoldRejected rejected -> {
                LOGGER.info("Seats for booking {} were not held: {}", rejected.bookingId(), rejected.reason());
                bookings.rejectAfterFailedHold(rejected.messageId(), rejected.bookingId());
            }
            // SeatsHeld is for payment-service; booking waits for the payment result.
            case SeatsHeld ignored -> { }
        }
    }
}
