package com.ticketflow.booking.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import com.ticketflow.booking.application.ShowQuote;
import com.ticketflow.common.logging.CorrelationId;
import com.ticketflow.common.logging.CorrelationIdRestClientInterceptor;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** The generated HTTP client against a real local HTTP server (the JDK's built-in one). */
class CatalogClientTest {

    private final Map<String, String> received = new ConcurrentHashMap<>();
    private HttpServer server;
    private volatile long delayMillis;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            received.put("uri", exchange.getRequestURI().toString());
            received.put("authorization", String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            received.put("correlation", String.valueOf(exchange.getRequestHeaders().getFirst("X-Correlation-Id")));
            sleep(delayMillis);
            byte[] body = """
                    {"showId":"00000000-0000-0000-0000-000000000001","status":"PUBLISHED",
                     "startsAt":"2026-12-31T19:00:00Z","currency":"KZT","totalMinor":5000,
                     "seats":[{"seatId":"00000000-0000-0000-0000-0000000000a1","label":"A1",
                               "priceMinor":5000,"status":"AVAILABLE"}]}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        SecurityContextHolder.clearContext();
        MDC.clear();
    }

    @Test
    void callsTheQuoteEndpointWithTheCallersTokenAndCorrelationId() {
        Jwt jwt = Jwt.withTokenValue("caller-token").header("alg", "HS256").subject("user").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        MDC.put(CorrelationId.MDC_KEY, "corr-7");
        UUID showId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID seatId = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

        ShowQuote quote = client(Duration.ofSeconds(2)).quote(showId, List.of(seatId));

        assertThat(received.get("uri")).isEqualTo("/api/v1/shows/" + showId + "/quote?seatIds=" + seatId);
        assertThat(received.get("authorization")).isEqualTo("Bearer caller-token");
        assertThat(received.get("correlation")).isEqualTo("corr-7");
        assertThat(quote.status()).isEqualTo("PUBLISHED");
        assertThat(quote.startsAt()).isEqualTo(Instant.parse("2026-12-31T19:00:00Z"));
        assertThat(quote.seats()).singleElement().satisfies(seat -> {
            assertThat(seat.label()).isEqualTo("A1");
            assertThat(seat.status()).isEqualTo("AVAILABLE");
        });
    }

    @Test
    void aSlowCatalogHitsTheReadTimeout() {
        delayMillis = 1_000;

        assertThatThrownBy(() -> client(Duration.ofMillis(200)).quote(UUID.randomUUID(), List.of(UUID.randomUUID())))
                .isInstanceOf(ResourceAccessException.class);
    }

    /** Built like the application does; the correlation interceptor is what Boot's builder customizer adds. */
    private CatalogClient client(Duration readTimeout) {
        var properties = new CatalogProperties(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                Duration.ofSeconds(1), readTimeout, new CatalogProperties.Breaker(5, 3, 50, Duration.ofSeconds(10)));
        var builder = RestClient.builder().requestInterceptor(new CorrelationIdRestClientInterceptor());
        return new CatalogClientConfiguration().catalogClient(builder, properties);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
