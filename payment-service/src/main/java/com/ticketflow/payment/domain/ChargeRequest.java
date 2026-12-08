package com.ticketflow.payment.domain;

import java.util.UUID;

/** What the provider needs for one charge attempt. attemptNumber starts at 1. */
public record ChargeRequest(UUID paymentId, Money amount, String paymentToken, int attemptNumber) {
}
