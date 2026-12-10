package com.ticketflow.payment.domain;

import java.util.UUID;

/** attemptNumber starts at 1. */
public record ChargeRequest(UUID paymentId, Money amount, String paymentToken, int attemptNumber) {
}
