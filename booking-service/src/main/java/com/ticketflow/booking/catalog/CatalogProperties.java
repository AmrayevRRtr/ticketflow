package com.ticketflow.booking.catalog;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How booking-service calls catalog-service (prefix booking.catalog, contract section 7).
 *
 * @param baseUrl        catalog-service root URL (CATALOG_SERVICE_URL)
 * @param connectTimeout give up if the TCP connection is not open after this time
 * @param readTimeout    give up if the answer does not arrive after this time
 * @param breaker        settings of the circuit breaker named catalog
 */
@ConfigurationProperties("booking.catalog")
public record CatalogProperties(
        URI baseUrl,
        @DefaultValue("1s") Duration connectTimeout,
        @DefaultValue("2s") Duration readTimeout,
        @DefaultValue Breaker breaker) {

    /**
     * @param slidingWindowSize  the last N calls the failure rate is computed from
     * @param minimumCalls       no decision before this many calls
     * @param failureRatePercent open when at least this share of the window failed
     * @param openDuration       stay open (fail fast) this long, then let test calls through; also Retry-After
     */
    public record Breaker(
            @DefaultValue("5") int slidingWindowSize,
            @DefaultValue("3") int minimumCalls,
            @DefaultValue("50") float failureRatePercent,
            @DefaultValue("10s") Duration openDuration) {
    }
}
