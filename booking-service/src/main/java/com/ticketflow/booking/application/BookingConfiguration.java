package com.ticketflow.booking.application;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(BookingProperties.class)
@EnableScheduling
class BookingConfiguration {

    /** One clock for all time decisions, so tests can use a fixed one. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
