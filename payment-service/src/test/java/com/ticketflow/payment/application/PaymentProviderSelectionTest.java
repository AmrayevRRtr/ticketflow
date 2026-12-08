package com.ticketflow.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.payment.domain.PaymentProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Checks that payments.provider picks exactly one provider bean. */
class PaymentProviderSelectionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PaymentConfiguration.class, StubPaymentProvider.class, SandboxPaymentProvider.class);

    @Test
    void stubIsTheDefault() {
        runner.run(context -> assertThat(context.getBean(PaymentProvider.class)).isInstanceOf(StubPaymentProvider.class));
    }

    @Test
    void sandboxIsChosenByProperty() {
        runner.withPropertyValues("payments.provider=sandbox", "payments.sandbox.limit-minor=500")
                .run(context -> {
                    assertThat(context.getBean(PaymentProvider.class)).isInstanceOf(SandboxPaymentProvider.class);
                    assertThat(context.getBean(PaymentProperties.class).sandbox().limitMinor()).isEqualTo(500);
                });
    }
}
