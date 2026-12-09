package com.ticketflow.catalog.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("ticketflow.catalog.show-cache")
record ShowCacheProperties(@DefaultValue("5m") Duration ttl, @DefaultValue("1000") long maximumSize) {

    ShowCacheProperties {
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("Show cache TTL must be positive");
        }
        if (maximumSize < 1) {
            throw new IllegalArgumentException("Show cache maximum size must be positive");
        }
    }
}
