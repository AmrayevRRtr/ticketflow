package com.ticketflow.payment.application;

import com.ticketflow.payment.domain.Money;
import java.util.UUID;

/** Input of a charge: built from the SeatsHeld event in Phase 2. */
public record ChargeCommand(UUID bookingId, UUID userId, Money amount, String paymentToken) {
}
