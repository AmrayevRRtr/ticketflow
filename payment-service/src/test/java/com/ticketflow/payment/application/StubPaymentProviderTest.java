package com.ticketflow.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.payment.domain.ChargeRequest;
import com.ticketflow.payment.domain.ChargeResult;
import com.ticketflow.payment.domain.FailureReason;
import com.ticketflow.payment.domain.Money;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StubPaymentProviderTest {

    private final StubPaymentProvider provider = new StubPaymentProvider();

    private ChargeResult charge(String token, int attempt) {
        return provider.charge(new ChargeRequest(UUID.randomUUID(), new Money(1_000, "KZT"), token, attempt));
    }

    @Test
    void okTokenApproves() {
        assertThat(charge("tok_ok", 1)).isEqualTo(ChargeResult.approve());
    }

    @Test
    void declinedTokenIsCardDeclined() {
        assertThat(charge("tok_declined", 1)).isEqualTo(ChargeResult.decline(FailureReason.CARD_DECLINED));
    }

    @Test
    void flakyTokenFailsTwiceThenApproves() {
        assertThat(charge("tok_flaky", 1)).isEqualTo(ChargeResult.decline(FailureReason.PROVIDER_ERROR));
        assertThat(charge("tok_flaky", 2)).isEqualTo(ChargeResult.decline(FailureReason.PROVIDER_ERROR));
        assertThat(charge("tok_flaky", 3)).isEqualTo(ChargeResult.approve());
    }

    @Test
    void unknownOrMissingTokenIsDeclined() {
        assertThat(charge("tok_other", 1)).isEqualTo(ChargeResult.decline(FailureReason.UNKNOWN_TOKEN));
        assertThat(charge(null, 1)).isEqualTo(ChargeResult.decline(FailureReason.UNKNOWN_TOKEN));
    }
}
