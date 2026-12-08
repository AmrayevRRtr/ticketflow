package com.ticketflow.booking.domain;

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

    public static Money zero(String currency) {
        return new Money(0, currency);
    }

    /** Adds two amounts of the same currency; mixing currencies is a programming error. */
    public Money plus(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("Cannot add " + other.currency + " to " + currency);
        }
        return new Money(Math.addExact(amountMinor, other.amountMinor), currency);
    }
}
