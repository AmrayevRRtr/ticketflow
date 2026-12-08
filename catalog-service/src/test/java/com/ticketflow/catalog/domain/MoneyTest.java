package com.ticketflow.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void validatesPositiveMinorUnitsAndNormalizesCurrency() {
        assertThat(new Money(1, null).currency()).isEqualTo("KZT");
        assertThat(new Money(100, "usd").currency()).isEqualTo("USD");
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(0, "KZT"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(-1, "KZT"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(1, "ABC"));
    }

    @Test
    void addsMinorUnitsWithoutRounding() {
        assertThat(new Money(30, "KZT").plus(new Money(12, "KZT"))).isEqualTo(new Money(42, "KZT"));
    }

    @Test
    void rejectsMixedCurrenciesAndOverflow() {
        assertThatThrownBy(() -> new Money(1, "KZT").plus(new Money(1, "USD")))
                .isInstanceOf(CatalogRuleException.class);
        assertThatThrownBy(() -> new Money(Long.MAX_VALUE, "KZT").plus(new Money(1, "KZT")))
                .isInstanceOf(CatalogRuleException.class);
    }
}
