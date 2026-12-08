package com.ticketflow.common.event;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.time.Instant;
import java.util.UUID;

/**
 * Fields every TicketFlow event has. Consumers deserialize into this type (or one of the three
 * topic interfaces); the JSON property eventType tells Jackson which record to create.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "eventType")
@JsonSubTypes({
        @JsonSubTypes.Type(BookingEvent.class),
        @JsonSubTypes.Type(InventoryEvent.class),
        @JsonSubTypes.Type(PaymentEvent.class)
})
public sealed interface TicketFlowEvent permits BookingEvent, InventoryEvent, PaymentEvent {

    /** Unique id of this message, used by idempotent consumers. */
    UUID messageId();

    Instant occurredAt();

    /** Also the Kafka key, so all events of one booking stay in one partition and in order. */
    UUID bookingId();
}
