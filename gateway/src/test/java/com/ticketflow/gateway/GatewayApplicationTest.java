package com.ticketflow.gateway;

import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayApplicationTest {

    private static final JwtProperties JWT = new JwtProperties(
            "test-secret-for-ticketflow-gateway-tests-only", "ticketflow-gateway-tests", 15);
    private static final JwtSecurity.Issuer ISSUER = new JwtSecurity.Issuer(JWT);
    private static final String ALLOWED_ORIGIN = "https://ticketflow.test";
    private static final String CORRELATION_HEADER = "X-Correlation-Id";
    private static final String DOWNSTREAM_CORRELATION_HEADER = "X-Downstream-Correlation-Id";
    private static final String DOWNSTREAM_AUTHORIZATION_HEADER = "X-Downstream-Authorization";
    private static final String DOWNSTREAM_PATH_HEADER = "X-Downstream-Path";

    private static final DisposableServer IDENTITY = startDownstream("identity");
    private static final DisposableServer CATALOG = startDownstream("catalog");
    private static final DisposableServer BOOKING = startDownstream("booking");
    private static final DisposableServer PAYMENT = startDownstream("payment");

    private final WebTestClient client;

    @Autowired
    GatewayApplicationTest(@LocalServerPort int port) {
        client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    @DynamicPropertySource
    static void gatewaySettings(DynamicPropertyRegistry properties) {
        properties.add("ticketflow.security.jwt.secret", JWT::secret);
        properties.add("ticketflow.security.jwt.issuer", JWT::issuer);
        properties.add("ticketflow.security.jwt.ttl-minutes", JWT::ttlMinutes);
        properties.add("ticketflow.gateway.identity-service-url", () -> addressOf(IDENTITY));
        properties.add("ticketflow.gateway.catalog-service-url", () -> addressOf(CATALOG));
        properties.add("ticketflow.gateway.booking-service-url", () -> addressOf(BOOKING));
        properties.add("ticketflow.gateway.payment-service-url", () -> addressOf(PAYMENT));
        properties.add("ticketflow.gateway.cors-allowed-origin", () -> ALLOWED_ORIGIN);
    }

    @AfterAll
    static void stopDownstreams() {
        IDENTITY.disposeNow();
        CATALOG.disposeNow();
        BOOKING.disposeNow();
        PAYMENT.disposeNow();
    }

    @Test
    void routesEveryServiceAndForwardsRequestHeadersAndQuery() {
        client.post().uri("/api/v1/auth/login")
                .exchange().expectStatus().isOk().expectBody(String.class).isEqualTo("identity");

        assertRoute("/api/v1/users/me", "identity");
        assertRoute("/api/v1/shows/demo/quote?seatIds=a,b", "catalog");
        assertRoute("/api/v1/bookings", "booking");
        assertRoute("/api/v1/payments/by-booking/demo", "payment");
    }

    @Test
    void returnsGeneratedCorrelationIdAndForwardsItToTheBackend() {
        HttpHeaders headers = client.get().uri("/api/v1/shows")
                .headers(headersToSend -> headersToSend.setBearerAuth(accessToken()))
                .exchange().expectStatus().isOk()
                .expectBody().returnResult().getResponseHeaders();

        String correlationId = headers.getFirst(CORRELATION_HEADER);
        assertThat(UUID.fromString(correlationId)).isNotNull();
        assertThat(headers.get(CORRELATION_HEADER)).containsExactly(correlationId);
        assertThat(headers.getFirst(DOWNSTREAM_CORRELATION_HEADER)).isEqualTo(correlationId);
    }

    @Test
    void offersTheFourSpecUrlsInTheSwaggerUi() {
        client.get().uri("/swagger-ui.html")
                .exchange().expectStatus().is3xxRedirection()
                .expectHeader().valueMatches("Location", ".*/swagger-ui/index.html");

        client.get().uri("/v3/api-docs/swagger-config")
                .exchange().expectStatus().isOk()
                .expectBody()
                .jsonPath("$.urls.length()").isEqualTo(4)
                .jsonPath("$.urls[?(@.url == '/v3/api-docs/identity-service')]").isNotEmpty()
                .jsonPath("$.urls[?(@.url == '/v3/api-docs/catalog-service')]").isNotEmpty()
                .jsonPath("$.urls[?(@.url == '/v3/api-docs/booking-service')]").isNotEmpty()
                .jsonPath("$.urls[?(@.url == '/v3/api-docs/payment-service')]").isNotEmpty();

        assertSpecRoute("identity-service", "identity");
        assertSpecRoute("catalog-service", "catalog");
        assertSpecRoute("booking-service", "booking");
        assertSpecRoute("payment-service", "payment");
    }

    @Test
    void handlesPreflightOnlyForTheConfiguredOrigin() {
        client.options().uri("/api/v1/shows")
                .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,X-Correlation-Id")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED_ORIGIN)
                .expectHeader().exists(CORRELATION_HEADER);

        client.options().uri("/api/v1/shows")
                .header(HttpHeaders.ORIGIN, "https://other.test")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .exchange().expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    @Test
    void servesGatewayReadinessAndDoesNotRouteUnmatchedPaths() {
        client.get().uri("/actuator/health/readiness")
                .exchange().expectStatus().isOk()
                .expectHeader().exists(CORRELATION_HEADER)
                .expectHeader().doesNotExist(DOWNSTREAM_PATH_HEADER)
                .expectBody().jsonPath("$.status").isEqualTo("UP");

        client.get().uri("/api/v1/unknown")
                .headers(headers -> headers.setBearerAuth(accessToken()))
                .exchange().expectStatus().isNotFound()
                .expectHeader().exists(CORRELATION_HEADER)
                .expectHeader().doesNotExist(DOWNSTREAM_PATH_HEADER);
    }

    @ParameterizedTest
    @ValueSource(strings = {"register", "login", "refresh"})
    void routesPublicAuthenticationPostsWithoutAToken(String operation) {
        String path = "/api/v1/auth/" + operation;
        client.post().uri(path)
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals(DOWNSTREAM_PATH_HEADER, path);
    }

    @Test
    void logoutStillRequiresAToken() {
        client.post().uri("/api/v1/auth/logout")
                .exchange().expectStatus().isUnauthorized()
                .expectHeader().doesNotExist(DOWNSTREAM_PATH_HEADER);
    }

    @Test
    void rejectsMissingOrMalformedTokensBeforeRouting() {
        client.get().uri("/api/v1/users/me")
                .exchange().expectStatus().isUnauthorized()
                .expectHeader().doesNotExist(DOWNSTREAM_PATH_HEADER)
                .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .expectBody().jsonPath("$.code").isEqualTo("UNAUTHORIZED")
                .jsonPath("$.correlationId").isNotEmpty();

        client.get().uri("/api/v1/users/me")
                .headers(headers -> headers.setBearerAuth("invalid"))
                .exchange().expectStatus().isUnauthorized()
                .expectHeader().doesNotExist(DOWNSTREAM_PATH_HEADER);
    }

    private void assertRoute(String path, String downstream) {
        String token = accessToken();
        client.get().uri(path)
                .headers(headers -> headers.setBearerAuth(token))
                .header(CORRELATION_HEADER, "client-correlation-id")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals(CORRELATION_HEADER, "client-correlation-id")
                .expectHeader().valueEquals(DOWNSTREAM_CORRELATION_HEADER, "client-correlation-id")
                .expectHeader().valueEquals(DOWNSTREAM_AUTHORIZATION_HEADER, "Bearer " + token)
                .expectHeader().valueEquals(DOWNSTREAM_PATH_HEADER, path)
                .expectBody(String.class).isEqualTo(downstream);
    }

    private void assertSpecRoute(String serviceId, String downstream) {
        client.get().uri("/v3/api-docs/" + serviceId)
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals(DOWNSTREAM_PATH_HEADER, "/v3/api-docs")
                .expectBody(String.class).isEqualTo(downstream);
    }

    private static DisposableServer startDownstream(String name) {
        return HttpServer.create().host("127.0.0.1").port(0)
                .handle((request, response) -> response
                        .header(CORRELATION_HEADER, "backend-correlation-id")
                        .header(DOWNSTREAM_PATH_HEADER, request.uri())
                        .header(DOWNSTREAM_CORRELATION_HEADER,
                                request.requestHeaders().get(CORRELATION_HEADER, ""))
                        .header(DOWNSTREAM_AUTHORIZATION_HEADER,
                                request.requestHeaders().get(HttpHeaders.AUTHORIZATION, ""))
                        .sendString(Mono.just(name)))
                .bindNow();
    }

    private static String accessToken() {
        return ISSUER.issue(UUID.randomUUID(), "gateway-test@example.test", List.of("ATTENDEE"), Instant.now());
    }

    private static String addressOf(DisposableServer server) {
        return "http://127.0.0.1:" + server.port();
    }
}
