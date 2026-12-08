package com.ticketflow.payment.domain;

/** A payment business rule was broken. The application layer turns it into 409 Conflict. */
public class PaymentRuleException extends RuntimeException {

    public PaymentRuleException(String message) {
        super(message);
    }
}
