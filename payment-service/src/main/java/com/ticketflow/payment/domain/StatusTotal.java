package com.ticketflow.payment.domain;

public record StatusTotal(PaymentStatus status, String currency, long count, long totalMinor) {
}
