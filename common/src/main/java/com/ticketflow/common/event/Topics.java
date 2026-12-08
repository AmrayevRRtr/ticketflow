package com.ticketflow.common.event;

import java.util.List;

/** Kafka topic names of contract section 6 and their dead-letter topics. */
public final class Topics {

    public static final String BOOKING_EVENTS = "booking.events";
    public static final String INVENTORY_EVENTS = "inventory.events";
    public static final String PAYMENT_EVENTS = "payment.events";

    public static final String DLT_SUFFIX = ".DLT";
    public static final String BOOKING_EVENTS_DLT = BOOKING_EVENTS + DLT_SUFFIX;
    public static final String INVENTORY_EVENTS_DLT = INVENTORY_EVENTS + DLT_SUFFIX;
    public static final String PAYMENT_EVENTS_DLT = PAYMENT_EVENTS + DLT_SUFFIX;

    public static final List<String> ALL = List.of(
            BOOKING_EVENTS, INVENTORY_EVENTS, PAYMENT_EVENTS,
            BOOKING_EVENTS_DLT, INVENTORY_EVENTS_DLT, PAYMENT_EVENTS_DLT);

    private Topics() {
    }

    /** The topic an event belongs to; the compiler checks that every event type is covered. */
    public static String of(TicketFlowEvent event) {
        return switch (event) {
            case BookingEvent ignored -> BOOKING_EVENTS;
            case InventoryEvent ignored -> INVENTORY_EVENTS;
            case PaymentEvent ignored -> PAYMENT_EVENTS;
        };
    }

    /** The dead-letter topic of a topic, for example payment.events.DLT. */
    public static String deadLetterOf(String topic) {
        return topic + DLT_SUFFIX;
    }
}
