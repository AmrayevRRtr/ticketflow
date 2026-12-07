package com.ticketflow.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.ticketflow.payment.domain.PaymentStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class PaymentMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PaymentMetrics metrics = new PaymentMetrics(registry);

    @Test
    void countersExistWithZeroBeforeTheFirstPayment() {
        assertThat(registry.find("payments.processed").counters()).hasSize(3)
                .allSatisfy(counter -> assertThat(counter.count()).isZero());
    }

    @Test
    void countsByResult() {
        metrics.processed(PaymentStatus.SUCCEEDED);
        metrics.processed(PaymentStatus.SUCCEEDED);

        assertThat(registry.get("payments.processed").tag("result", "succeeded").counter().count()).isEqualTo(2);
    }

    @Test
    void pendingIsNotAResult() {
        assertThatIllegalArgumentException().isThrownBy(() -> metrics.processed(PaymentStatus.PENDING));
    }
}
