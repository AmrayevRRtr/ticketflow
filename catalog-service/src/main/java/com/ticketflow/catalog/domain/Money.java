package com.ticketflow.catalog.domain;

import java.util.Currency;
import java.util.Locale;

public record Money(long amountMinor, String currency) {

    public Money {
        if (amountMinor <= 0) {
            throw new IllegalArgumentException("Price must be positive");
        }
        currency = currency == null ? "KZT" : Currency.getInstance(currency.toUpperCase(Locale.ROOT)).getCurrencyCode();
    }

    public Money plus(Money other) {
        if (!currency.equals(other.currency)) {
            throw new CatalogRuleException("All seats in a quote must use the same currency");
        }
        try {
            return new Money(Math.addExact(amountMinor, other.amountMinor), currency);
        } catch (ArithmeticException overflow) {
            throw new CatalogRuleException("The quote total is too large");
        }
    }
}
