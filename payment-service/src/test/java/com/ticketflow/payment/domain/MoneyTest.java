package com.ticketflow.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void acceptsMinorUnitsAndAnIsoCurrency() {
        Money money = new Money(150_000, "KZT");
        assertThat(money.isPositive()).isTrue();
        assertThat(new Money(0, "KZT").isPositive()).isFalse();
    }

    @Test
    void rejectsNegativeAmountsAndBadCurrencies() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(-1, "KZT"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(100, "kzt"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(100, "TENGE"));
    }
}
