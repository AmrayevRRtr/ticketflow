package com.ticketflow.booking.catalog;

import com.ticketflow.booking.application.CatalogGateway;
import com.ticketflow.booking.application.ShowQuote;
import com.ticketflow.common.error.DependencyUnavailableException;
import com.ticketflow.common.error.NotFoundException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/**
 * The real CatalogGateway (contract section 7): calls catalog through the circuit breaker named
 * catalog. Fallback: when the breaker is open, or the call fails (timeout, connection refused, 5xx),
 * the caller gets DependencyUnavailableException, which common.error answers as 503 + Retry-After.
 */
@Component
@Profile("!" + StubProfile.NAME)
class HttpCatalogGateway implements CatalogGateway {

    private static final Logger LOGGER = LoggerFactory.getLogger(HttpCatalogGateway.class);

    private final CatalogClient client;
    private final CircuitBreaker circuitBreaker;
    private final int retryAfterSeconds;

    HttpCatalogGateway(CatalogClient client, CircuitBreaker circuitBreaker, CatalogProperties properties) {
        this.client = client;
        this.circuitBreaker = circuitBreaker;
        this.retryAfterSeconds = (int) properties.breaker().openDuration().toSeconds();
    }

    @Override
    public ShowQuote quote(UUID showId, List<UUID> seatIds) {
        try {
            return circuitBreaker.executeSupplier(() -> client.quote(showId, seatIds));
        } catch (HttpClientErrorException.NotFound exception) {
            throw new NotFoundException("Show " + showId + " or one of its seats was not found");
        } catch (CallNotPermittedException exception) {
            LOGGER.warn("Catalog circuit breaker is OPEN, failing fast");
            throw unavailable();
        } catch (RestClientException exception) {
            LOGGER.warn("Catalog quote failed ({}), breaker state {}", exception.getMessage(), circuitBreaker.getState());
            throw unavailable();
        }
    }

    private DependencyUnavailableException unavailable() {
        return new DependencyUnavailableException("Catalog is not available, try again later", retryAfterSeconds);
    }
}
