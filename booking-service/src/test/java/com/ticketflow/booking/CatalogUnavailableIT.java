package com.ticketflow.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.IOException;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/** The real HttpCatalogGateway with catalog stopped: POST /bookings answers 503 + Retry-After and the breaker opens. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // Cached contexts close at JVM exit, after the containers stopped: a running OutboxRelay
        // must give up on the dead database quickly instead of the default 30 s.
        "spring.datasource.hikari.connection-timeout=2000",
        "ticketflow.security.jwt.secret=" + CatalogUnavailableIT.JWT_SECRET,
        "ticketflow.security.jwt.issuer=" + CatalogUnavailableIT.JWT_ISSUER,
        "ticketflow.security.jwt.ttl-minutes=15"
})
@Testcontainers(disabledWithoutDocker = true)
class CatalogUnavailableIT {

    static final String JWT_SECRET = "integration-test-secret-with-32-plus-chars";
    static final String JWT_ISSUER = "ticketflow-test";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.2");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        String stoppedCatalog = "http://127.0.0.1:" + freePort();
        registry.add("booking.catalog.base-url", () -> stoppedCatalog);
    }

    private final TestRestTemplate http;
    private final CircuitBreaker catalogBreaker;

    @Autowired
    CatalogUnavailableIT(TestRestTemplate http, CircuitBreaker catalogBreaker) {
        this.http = http;
        this.catalogBreaker = catalogBreaker;
    }

    @Test
    void bookingAnswers503WithRetryAfterAndTheBreakerOpens() {
        for (int call = 0; call < 3; call++) {
            ResponseEntity<String> response = book();
            assertThat(response.getStatusCode().value()).isEqualTo(503);
            assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("10");
            assertThat(response.getBody()).contains("DEPENDENCY_UNAVAILABLE");
        }
        assertThat(catalogBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(book().getStatusCode().value()).isEqualTo(503);
    }

    private ResponseEntity<String> book() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(new JwtSecurity.Issuer(new JwtProperties(JWT_SECRET, JWT_ISSUER, 15))
                .issue(UUID.randomUUID(), "user@example.test", List.of("ATTENDEE"), Instant.now()));
        return http.exchange("/api/v1/bookings", HttpMethod.POST, new HttpEntity<>(Map.of("showId", UUID.randomUUID(),
                "seatIds", List.of(UUID.randomUUID()), "paymentToken", "tok_ok"), headers), String.class);
    }

    /** A port nobody listens on, so every call gets "connection refused", like a stopped catalog. */
    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
