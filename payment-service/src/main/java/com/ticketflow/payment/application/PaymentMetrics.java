package com.ticketflow.payment.application;

import com.ticketflow.payment.domain.PaymentStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Business metric payments_processed_total{result=succeeded|failed|refunded} (contract section 8). */
@Component
public class PaymentMetrics {

    private final MeterRegistry registry;

    public PaymentMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void processed(PaymentStatus result) {
        Counter.builder("payments.processed")
                .description("Payments that reached a final result")
                .tag("result", result.name().toLowerCase(Locale.ROOT))
                .register(registry)
                .increment();
    }
}
