package com.ticketflow.payment.domain;

/** Number and sum of payments with one status and currency, for the admin statistics. */
public record StatusTotal(PaymentStatus status, String currency, long count, long totalMinor) {
}
