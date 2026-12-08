package com.ticketflow.booking.domain;

/** A booking business rule was broken. The application layer turns it into 409 Conflict. */
public class BookingRuleException extends RuntimeException {

    public BookingRuleException(String message) {
        super(message);
    }
}
