package com.ticketflow.catalog.messaging;

import com.ticketflow.catalog.application.SeatHoldService;
import com.ticketflow.common.event.BookingCreated;
import com.ticketflow.common.event.BookingEvent;
import com.ticketflow.common.event.InventoryEvent;
import com.ticketflow.common.event.SeatsHeld;
import com.ticketflow.common.event.SeatsHoldRejected;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.kafka.EventPublisher;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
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

    private final SeatHoldService holds;
    private final EventPublisher publisher;
    private final Clock clock;

    public CatalogBookingListener(SeatHoldService holds, EventPublisher publisher, Clock clock) {
        this.holds = holds;
        this.publisher = publisher;
        this.clock = clock;
    }

    @KafkaListener(topics = Topics.BOOKING_EVENTS, groupId = "catalog-service")
    public void onBookingEvent(BookingEvent event) throws ExecutionException, InterruptedException {
        if (!(event instanceof BookingCreated created)) {
            return;
        }

        var outcome = holds.hold(created.bookingId(), created.showId(), created.seatIds());
        Instant occurredAt = clock.instant();
        InventoryEvent response = switch (outcome) {
            case HELD -> new SeatsHeld(messageId(SeatsHeld.class, created.bookingId()), occurredAt,
                    created.bookingId(), created.userId(), created.showId(), created.seatIds(), created.totalMinor(),
                    created.currency(), created.paymentToken());
            case SEAT_UNAVAILABLE -> rejected(created, occurredAt, SeatsHoldRejected.Reason.SEAT_UNAVAILABLE);
            case SHOW_NOT_PUBLISHED -> rejected(created, occurredAt, SeatsHoldRejected.Reason.SHOW_NOT_PUBLISHED);
            case CONFLICT -> rejected(created, occurredAt, SeatsHoldRejected.Reason.CONFLICT);
        };

        // Hold transactions have ended. A broker failure throws so the shared listener can retry.
        publisher.publish(response).get();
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
