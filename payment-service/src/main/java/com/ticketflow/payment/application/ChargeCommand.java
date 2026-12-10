package com.ticketflow.payment.application;

import com.ticketflow.payment.domain.Money;
import java.util.UUID;

public record ChargeCommand(UUID bookingId, UUID userId, Money amount, String paymentToken) {
}
