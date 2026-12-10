package com.ticketflow.booking.application;

import com.ticketflow.booking.persistence.OutboxMessage;
import com.ticketflow.booking.persistence.OutboxStore;
import com.ticketflow.common.kafka.EventPublisher;
import com.ticketflow.common.logging.CorrelationId;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sends outbox rows to Kafka in order (ADR-0004). A failed send stops the run so the order per booking
 * is kept; a crash between send and mark sends a row again, so consumers must be idempotent.
 */
@Component
public class OutboxRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxStore outbox;
    private final EventPublisher publisher;
    private final BookingProperties properties;
    private final Clock clock;

    public OutboxRelay(OutboxStore outbox, EventPublisher publisher, BookingProperties properties, Clock clock) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${booking.outbox.relay-interval:500ms}")
    @Transactional
    public void relay() {
        List<UUID> sent = new ArrayList<>();
        for (OutboxMessage message : outbox.lockUnpublished(properties.outbox().batchSize())) {
            if (!send(message)) {
                break;
            }
            sent.add(message.id());
        }
        if (!sent.isEmpty()) {
            outbox.markPublished(sent, clock.instant());
        }
    }

    /** The producer timeouts bound the wait; the stored correlation id goes into the MDC for the Kafka header. */
    private boolean send(OutboxMessage message) {
        try (MDC.MDCCloseable ignored = message.correlationId() == null ? null
                : MDC.putCloseable(CorrelationId.MDC_KEY, message.correlationId())) {
            publisher.publish(message.topic(), message.event()).get();
            LOGGER.info("Published {} for booking {}", message.event().getClass().getSimpleName(),
                    message.event().bookingId());
            return true;
        } catch (ExecutionException | RuntimeException exception) {
            // ExecutionException: the broker did not acknowledge in time; RuntimeException: the producer refused at once.
            LOGGER.warn("Kafka did not take outbox event {}, will retry: {}", message.id(), exception.toString());
            return false;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
