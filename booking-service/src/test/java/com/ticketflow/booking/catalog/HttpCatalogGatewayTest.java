package com.ticketflow.booking.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.booking.application.ShowQuote;
import com.ticketflow.common.error.DependencyUnavailableException;
import com.ticketflow.common.error.NotFoundException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

class HttpCatalogGatewayTest {

    private final CatalogProperties properties = new CatalogProperties(URI.create("http://catalog"),
            Duration.ofSeconds(1), Duration.ofSeconds(2),
            new CatalogProperties.Breaker(5, 3, 50, Duration.ofSeconds(10)));
    private final CatalogClient client = mock(CatalogClient.class);
    private final CircuitBreaker breaker = CatalogClientConfiguration.circuitBreaker(properties.breaker());
    private final HttpCatalogGateway gateway = new HttpCatalogGateway(client, breaker, properties);
    private final UUID showId = UUID.randomUUID();
    private final List<UUID> seats = List.of(UUID.randomUUID());

    @Test
    void aHealthyCatalogAnswersTheQuote() {
        ShowQuote quote = new ShowQuote(showId, "PUBLISHED", Instant.now(), "KZT", 5_000, List.of());
        when(client.quote(showId, seats)).thenReturn(quote);

        assertThat(gateway.quote(showId, seats)).isSameAs(quote);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void afterThreeFailuresTheBreakerOpensAndAnswers503WithoutCallingCatalog() {
        when(client.quote(any(), any())).thenThrow(new ResourceAccessException("Read timed out"));

        for (int call = 0; call < 3; call++) {
            assertThatThrownBy(() -> gateway.quote(showId, seats)).isInstanceOf(DependencyUnavailableException.class);
        }
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThatThrownBy(() -> gateway.quote(showId, seats))
                .isInstanceOfSatisfying(DependencyUnavailableException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(exception.getRetryAfterSeconds()).isEqualTo(10);
                });
        // The fourth call failed fast: catalog was called only three times.
        verify(client, times(3)).quote(any(), any());
    }

    @Test
    void serverErrorsCountAsFailuresToo() {
        when(client.quote(any(), any())).thenThrow(new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR));

        for (int call = 0; call < 3; call++) {
            assertThatThrownBy(() -> gateway.quote(showId, seats)).isInstanceOf(DependencyUnavailableException.class);
        }
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @Test
    void anUnknownShowIs404AndDoesNotOpenTheBreaker() {
        when(client.quote(any(), any())).thenThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND,
                "Not Found", null, null, null));

        for (int call = 0; call < 5; call++) {
            assertThatThrownBy(() -> gateway.quote(showId, seats)).isInstanceOf(NotFoundException.class);
        }
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void oneFailureOutOfThreeKeepsTheBreakerClosed() {
        ShowQuote quote = new ShowQuote(showId, "PUBLISHED", Instant.now(), "KZT", 5_000, List.of());
        when(client.quote(any(), any()))
                .thenThrow(new ResourceAccessException("Connection refused"))
                .thenReturn(quote, quote);

        assertThatThrownBy(() -> gateway.quote(showId, seats)).isInstanceOf(DependencyUnavailableException.class);
        gateway.quote(showId, seats);
        gateway.quote(showId, seats);

        // 1 of 3 = 33 % failures, below the 50 % threshold.
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
