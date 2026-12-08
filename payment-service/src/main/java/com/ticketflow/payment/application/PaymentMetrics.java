package com.ticketflow.payment.application;

import com.ticketflow.payment.domain.PaymentStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Business metric payments_processed_total{result=succeeded|failed|refunded} (contract section 8).
 * The counters are registered at startup, so Prometheus shows them with 0 before the first payment.
 */
@Component
public class PaymentMetrics {

    private static final List<PaymentStatus> RESULTS =
            List.of(PaymentStatus.SUCCEEDED, PaymentStatus.FAILED, PaymentStatus.REFUNDED);

    private final Map<PaymentStatus, Counter> counters = new EnumMap<>(PaymentStatus.class);

    public PaymentMetrics(MeterRegistry registry) {
        for (PaymentStatus result : RESULTS) {
            counters.put(result, Counter.builder("payments.processed")
                    .description("Payments that reached a final result")
                    .tag("result", result.name().toLowerCase(Locale.ROOT))
                    .register(registry));
        }
    }

    public void processed(PaymentStatus result) {
        Counter counter = counters.get(result);
        if (counter == null) {
            throw new IllegalArgumentException("No final result: " + result);
        }
        counter.increment();
    }
}
