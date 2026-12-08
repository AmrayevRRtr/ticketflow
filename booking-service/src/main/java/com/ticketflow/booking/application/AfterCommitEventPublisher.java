package com.ticketflow.booking.application;

import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.kafka.EventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * BookingService raises events inside its transaction; they are sent to Kafka only after the
 * transaction commits, so a rolled-back booking never produces an event.
 * Known gap: if the service dies between commit and send, the event is lost. Phase 3 replaces
 * this class with the transactional outbox.
 */
@Component
class AfterCommitEventPublisher {

    private static final Logger LOGGER = LoggerFactory.getLogger(AfterCommitEventPublisher.class);

    private final EventPublisher publisher;

    AfterCommitEventPublisher(EventPublisher publisher) {
        this.publisher = publisher;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void afterCommit(TicketFlowEvent event) {
        publisher.publish(event).whenComplete((result, error) -> {
            if (error != null) {
                LOGGER.error("Could not publish {} for booking {}",
                        event.getClass().getSimpleName(), event.bookingId(), error);
            } else {
                LOGGER.info("Published {} for booking {}", event.getClass().getSimpleName(), event.bookingId());
            }
        });
    }
}
