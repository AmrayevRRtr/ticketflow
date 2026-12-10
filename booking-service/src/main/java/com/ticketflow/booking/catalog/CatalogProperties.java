package com.ticketflow.booking.catalog;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("booking.catalog")
public record CatalogProperties(
        URI baseUrl,
        @DefaultValue("1s") Duration connectTimeout,
        @DefaultValue("2s") Duration readTimeout,
        @DefaultValue Breaker breaker) {

    /** openDuration is also the Retry-After value of the 503. */
    public record Breaker(
            @DefaultValue("5") int slidingWindowSize,
            @DefaultValue("3") int minimumCalls,
            @DefaultValue("50") float failureRatePercent,
            @DefaultValue("10s") Duration openDuration) {
    }
}
