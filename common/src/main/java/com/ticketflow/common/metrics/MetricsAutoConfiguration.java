package com.ticketflow.common.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryCustomizer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/** Adds the tag application=spring.application.name to every meter of every service. */
@AutoConfiguration
@ConditionalOnClass({MeterRegistry.class, MeterRegistryCustomizer.class})
public class MetricsAutoConfiguration {

    @Bean
    MeterRegistryCustomizer<MeterRegistry> ticketflowApplicationTag(
            @Value("${spring.application.name:unknown}") String application) {
        return registry -> registry.config().commonTags("application", application);
    }
}
