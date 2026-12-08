package com.ticketflow.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.payment.domain.ChargeRequest;
import com.ticketflow.payment.domain.ChargeResult;
import com.ticketflow.payment.domain.FailureReason;
import com.ticketflow.payment.domain.Money;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SandboxPaymentProviderTest {

    private final SandboxPaymentProvider provider =
            new SandboxPaymentProvider(new PaymentProperties("sandbox", new PaymentProperties.Sandbox(1_000_000)));

    private ChargeResult charge(long amountMinor) {
        return provider.charge(new ChargeRequest(UUID.randomUUID(), new Money(amountMinor, "KZT"), "any", 1));
    }

    @Test
    void approvesUpToTheLimit() {
        assertThat(charge(1_000_000)).isEqualTo(ChargeResult.approve());
    }

    @Test
    void declinesAboveTheLimit() {
        assertThat(charge(1_000_001)).isEqualTo(ChargeResult.decline(FailureReason.INSUFFICIENT_FUNDS));
    }
}
