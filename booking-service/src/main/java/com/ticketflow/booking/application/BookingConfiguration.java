package com.ticketflow.booking.application;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class BookingConfiguration {

    /** One clock for all time decisions, so tests can use a fixed one. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
