package com.ticketflow.gateway.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.testcontainers.containers.ComposeContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * End-to-end test of the whole system: builds and starts docker-compose.yml and talks only to the gateway.
 * Runs with {@code mvn -pl gateway -am verify -Pe2e}; port 8080 must be free.
 */
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BookingFlowE2E {

    private static final String GATEWAY = "http://localhost:8080";
    // Seeded by identity migration V2; the demo password is documented in README.md.
    private static final String ORGANISER = "organiser@ticketflow.test";
    private static final String DEMO_PASSWORD = "LocalDemo123!";
    private static final Duration EVENTUAL = Duration.ofSeconds(30);

    @Container
    static final ComposeContainer SYSTEM = new ComposeContainer(new File("../docker-compose.yml"))
            .withLocalCompose(true)
            .withBuild(true)
            .withEnv(testEnvironment())
            .waitingFor("gateway", Wait.forHealthcheck().withStartupTimeout(Duration.ofMinutes(10)));

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private String attendee;
    private String organiser;

    @BeforeAll
    void registerAndLogin() throws Exception {
        String email = "e2e-" + UUID.randomUUID() + "@ticketflow.test";
        Response registered = call("POST", "/api/v1/auth/register", null,
                Map.of("email", email, "password", "E2ePassword1!", "displayName", "E2E attendee"));
        assertThat(registered.status()).isEqualTo(201);

        attendee = login(email, "E2ePassword1!");
        organiser = login(ORGANISER, DEMO_PASSWORD);
        assertThat(call("GET", "/api/v1/users/me", attendee, null).body().get("email").asText()).isEqualTo(email);
    }

    @Test
    void paidBookingIsConfirmedAndSeatsAreSold() throws Exception {
        Show show = publishedShow(Duration.ofDays(7));
        String booking = book(show, show.seats().subList(0, 2), "tok_ok");

        awaitBooking(booking, "CONFIRMED");
        awaitSeats(show, show.seats().subList(0, 2), "SOLD");
        assertThat(paymentStatus(booking)).isEqualTo("SUCCEEDED");
    }

    @Test
    void declinedPaymentCancelsBookingAndReleasesSeats() throws Exception {
        Show show = publishedShow(Duration.ofDays(7));
        String booking = book(show, show.seats().subList(0, 2), "tok_declined");

        JsonNode cancelled = awaitBooking(booking, "CANCELLED");
        assertThat(cancelled.get("cancelReason").asText()).isEqualTo("PAYMENT_FAILED");
        assertThat(cancelled.get("refundEligible").asBoolean()).isFalse();
        awaitSeats(show, show.seats().subList(0, 2), "AVAILABLE");
        assertThat(paymentStatus(booking)).isEqualTo("FAILED");
    }

    @Test
    void cancellingWellBeforeTheShowRefundsThePayment() throws Exception {
        Show show = publishedShow(Duration.ofDays(7));
        String booking = confirmedBooking(show);

        JsonNode cancelled = call("POST", "/api/v1/bookings/" + booking + "/cancel", attendee, null).ok();
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("refundEligible").asBoolean()).isTrue();
        awaitSeats(show, show.seats().subList(0, 2), "AVAILABLE");
        await().atMost(EVENTUAL).until(() -> paymentStatus(booking).equals("REFUNDED"));
        assertThat(call("POST", "/api/v1/bookings/" + booking + "/cancel", attendee, null).status()).isEqualTo(409);
    }

    @Test
    void cancellingShortlyBeforeTheShowKeepsThePayment() throws Exception {
        Show show = publishedShow(Duration.ofHours(2));
        String booking = confirmedBooking(show);

        JsonNode cancelled = call("POST", "/api/v1/bookings/" + booking + "/cancel", attendee, null).ok();
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("refundEligible").asBoolean()).isFalse();
        awaitSeats(show, show.seats().subList(0, 2), "AVAILABLE");
        // The refund decision is asynchronous: give payment-service time to consume BookingCancelled.
        await().pollDelay(Duration.ofSeconds(5)).atMost(EVENTUAL)
                .until(() -> paymentStatus(booking).equals("SUCCEEDED"));
    }

    private String confirmedBooking(Show show) throws Exception {
        String booking = book(show, show.seats().subList(0, 2), "tok_ok");
        awaitBooking(booking, "CONFIRMED");
        return booking;
    }

    private Show publishedShow(Duration startsIn) throws Exception {
        String startsAt = Instant.now().plus(startsIn).truncatedTo(ChronoUnit.SECONDS).toString();
        String id = call("POST", "/api/v1/shows", organiser,
                Map.of("title", "E2E show " + UUID.randomUUID(), "city", "Almaty", "startsAt", startsAt))
                .expect(201).get("id").asText();
        JsonNode seats = call("POST", "/api/v1/shows/" + id + "/seats", organiser,
                Map.of("rows", 1, "seatsPerRow", 3, "priceMinor", 500000, "currency", "KZT")).expect(201);
        call("POST", "/api/v1/shows/" + id + "/publish", organiser, null).ok();

        List<String> seatIds = new ArrayList<>();
        seats.forEach(seat -> seatIds.add(seat.get("id").asText()));
        return new Show(id, seatIds);
    }

    private String book(Show show, List<String> seats, String paymentToken) throws Exception {
        JsonNode booking = call("POST", "/api/v1/bookings", attendee,
                Map.of("showId", show.id(), "seatIds", seats, "paymentToken", paymentToken)).expect(201);
        assertThat(booking.get("status").asText()).isEqualTo("PENDING");
        return booking.get("id").asText();
    }

    private JsonNode awaitBooking(String id, String status) {
        return await().atMost(EVENTUAL).until(
                () -> call("GET", "/api/v1/bookings/" + id, attendee, null).ok(),
                booking -> booking.get("status").asText().equals(status));
    }

    private void awaitSeats(Show show, List<String> seats, String status) {
        await().atMost(EVENTUAL).until(() -> {
            JsonNode all = call("GET", "/api/v1/shows/" + show.id() + "/seats", attendee, null).ok();
            List<String> statuses = new ArrayList<>();
            all.forEach(seat -> {
                if (seats.contains(seat.get("id").asText())) {
                    statuses.add(seat.get("status").asText());
                }
            });
            return statuses.size() == seats.size() && statuses.stream().allMatch(status::equals);
        });
    }

    private String paymentStatus(String booking) throws Exception {
        Response payment = call("GET", "/api/v1/payments/by-booking/" + booking, attendee, null);
        return payment.status() == 200 ? payment.body().get("status").asText() : "HTTP " + payment.status();
    }

    private String login(String email, String password) throws Exception {
        return call("POST", "/api/v1/auth/login", null, Map.of("email", email, "password", password))
                .ok().get("accessToken").asText();
    }

    private Response call(String method, String path, String token, Object body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(GATEWAY + path))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("X-Correlation-Id", "e2e-" + UUID.randomUUID())
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode parsed = response.body().isBlank() ? json.nullNode() : json.readTree(response.body());
        return new Response(response.statusCode(), parsed, method + " " + path);
    }

    /** Throwaway values for the isolated compose project; nothing here is a real secret. */
    private static Map<String, String> testEnvironment() {
        return Map.ofEntries(
                Map.entry("JWT_SECRET", "e2e-only-jwt-secret-that-is-long-enough-123"),
                Map.entry("JWT_ISSUER", "ticketflow"),
                Map.entry("JWT_TTL_MINUTES", "15"),
                Map.entry("REFRESH_TTL_DAYS", "7"),
                Map.entry("CORS_ALLOWED_ORIGIN", "http://localhost:3000"),
                Map.entry("KAFKA_BOOTSTRAP_SERVERS", "kafka:9092"),
                Map.entry("IDENTITY_DB_PASSWORD", "e2e-identity"),
                Map.entry("CATALOG_DB_PASSWORD", "e2e-catalog"),
                Map.entry("BOOKING_DB_PASSWORD", "e2e-booking"),
                Map.entry("PAYMENT_DB_PASSWORD", "e2e-payment"),
                Map.entry("PAYMENTS_PROVIDER", "stub"),
                Map.entry("CATALOG_SERVICE_URL", "http://catalog-service:8080"),
                Map.entry("REFUND_WINDOW_HOURS", "24"));
    }

    private record Show(String id, List<String> seats) {
    }

    private record Response(int status, JsonNode body, String request) {

        JsonNode ok() {
            return expect(200);
        }

        JsonNode expect(int wanted) {
            assertThat(status).as("%s returned %s", request, body).isEqualTo(wanted);
            return body;
        }
    }
}
