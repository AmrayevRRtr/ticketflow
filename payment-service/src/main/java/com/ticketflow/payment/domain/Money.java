package com.ticketflow.payment.domain;

import java.util.Objects;

/** An amount in minor units (tiyn, cents) and an ISO currency code. Never floating point. */
public record Money(long amountMinor, String currency) {

    public static final String DEFAULT_CURRENCY = "KZT";

    public Money {
        Objects.requireNonNull(currency, "currency");
        if (!currency.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Currency must be a three-letter ISO code");
        }
        if (amountMinor < 0) {
            throw new IllegalArgumentException("Amount cannot be negative");
        }
    }

    public boolean isPositive() {
        return amountMinor > 0;
    }
}
