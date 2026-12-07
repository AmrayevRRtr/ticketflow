package com.ticketflow.common.event;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** Events on topic payment.events, published by payment-service. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "eventType")
@JsonSubTypes({
        @JsonSubTypes.Type(value = PaymentSucceeded.class, name = "PaymentSucceeded"),
        @JsonSubTypes.Type(value = PaymentFailed.class, name = "PaymentFailed")
})
public sealed interface PaymentEvent extends TicketFlowEvent permits PaymentSucceeded, PaymentFailed {
}
