package com.ticketflow.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void addsAmountsOfTheSameCurrency() {
        assertThat(new Money(1500, "KZT").plus(new Money(2500, "KZT"))).isEqualTo(new Money(4000, "KZT"));
    }

    @Test
    void refusesToMixCurrencies() {
        assertThatThrownBy(() -> new Money(1, "KZT").plus(new Money(1, "USD")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNegativeAmountsAndBadCurrencyCodes() {
        assertThatThrownBy(() -> new Money(-1, "KZT")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Money(1, "kzt")).isInstanceOf(IllegalArgumentException.class);
    }
}
