package com.ticketflow.catalog.application;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class CatalogConfiguration {

    @Bean
    Clock catalogClock() {
        return Clock.systemUTC();
    }
}
