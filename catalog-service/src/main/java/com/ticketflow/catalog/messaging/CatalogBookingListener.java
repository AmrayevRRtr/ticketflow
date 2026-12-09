package com.ticketflow.catalog.messaging;

import com.ticketflow.catalog.application.SeatHoldService;
import com.ticketflow.common.event.BookingCancelled;
import com.ticketflow.common.event.BookingConfirmed;
import com.ticketflow.common.event.BookingCreated;
import com.ticketflow.common.event.BookingEvent;
import com.ticketflow.common.event.InventoryEvent;
import com.ticketflow.common.event.SeatsHeld;
import com.ticketflow.common.event.SeatsHoldRejected;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.kafka.EventPublisher;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class CatalogBookingListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(CatalogBookingListener.class);

    private final SeatHoldService seats;
    private final EventPublisher publisher;

    public CatalogBookingListener(SeatHoldService seats, EventPublisher publisher) {
        this.seats = seats;
        this.publisher = publisher;
    }

    @KafkaListener(topics = Topics.BOOKING_EVENTS, groupId = SeatHoldService.CONSUMER)
    public void onBookingEvent(BookingEvent event) throws ExecutionException, InterruptedException {
        switch (event) {
            case BookingCreated created -> publishHoldOutcome(created);
            case BookingConfirmed confirmed -> seats.confirm(confirmed);
            case BookingCancelled cancelled -> seats.cancel(cancelled);
        }
    }

    private void publishHoldOutcome(BookingCreated created) throws ExecutionException, InterruptedException {
        var pending = seats.hold(created);
        if (pending.isEmpty()) {
            return;
        }

        var outcome = pending.get().outcome();
        Instant occurredAt = pending.get().occurredAt();
        InventoryEvent response = switch (outcome) {
            case HELD -> new SeatsHeld(messageId(SeatsHeld.class, created.bookingId()), occurredAt,
                    created.bookingId(), created.userId(), created.showId(), created.seatIds(), created.totalMinor(),
                    created.currency(), created.paymentToken());
            case SEAT_UNAVAILABLE -> rejected(created, occurredAt, SeatsHoldRejected.Reason.SEAT_UNAVAILABLE);
            case SHOW_NOT_PUBLISHED -> rejected(created, occurredAt, SeatsHoldRejected.Reason.SHOW_NOT_PUBLISHED);
            case CONFLICT -> rejected(created, occurredAt, SeatsHoldRejected.Reason.CONFLICT);
        };

        // A send failure keeps the committed reply pending for the Kafka listener retry.
        publisher.publish(response).get();
        seats.markHoldPublished(created.messageId());
        LOGGER.info("Seat hold for booking {}: {}", created.bookingId(), outcome);
    }

    private static SeatsHoldRejected rejected(BookingCreated event, Instant occurredAt,
                                              SeatsHoldRejected.Reason reason) {
        return new SeatsHoldRejected(messageId(SeatsHoldRejected.class, event.bookingId()), occurredAt,
                event.bookingId(), event.showId(), event.seatIds(), reason);
    }

    private static UUID messageId(Class<? extends InventoryEvent> eventType, UUID bookingId) {
        String identity = "catalog-service/" + eventType.getSimpleName() + "/" + bookingId;
        return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
    }
}
