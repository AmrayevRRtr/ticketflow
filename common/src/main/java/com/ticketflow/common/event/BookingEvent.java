package com.ticketflow.common.event;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** Events on topic booking.events, published by booking-service. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "eventType")
@JsonSubTypes({
        @JsonSubTypes.Type(value = BookingCreated.class, name = "BookingCreated"),
        @JsonSubTypes.Type(value = BookingConfirmed.class, name = "BookingConfirmed"),
        @JsonSubTypes.Type(value = BookingCancelled.class, name = "BookingCancelled")
})
public sealed interface BookingEvent extends TicketFlowEvent
        permits BookingCreated, BookingConfirmed, BookingCancelled {
}
