package com.ticketflow.common.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryCustomizer;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class MetricsAutoConfigurationTest {

    @Test
    @SuppressWarnings("unchecked")
    void everyMeterGetsTheApplicationTag() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(MetricsAutoConfiguration.class))
                .withPropertyValues("spring.application.name=payment-service")
                .run(context -> {
                    MeterRegistry registry = new SimpleMeterRegistry();
                    context.getBean(MeterRegistryCustomizer.class).customize(registry);

                    registry.counter("payments.processed", "result", "succeeded").increment();

                    assertThat(registry.get("payments.processed").counter().getId().getTag("application"))
                            .isEqualTo("payment-service");
                });
    }
}
