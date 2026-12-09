package com.ticketflow.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Walking skeleton of booking-service on real PostgreSQL and Kafka: POST /bookings stores a
 * PENDING booking and BookingCreated appears on booking.events with key = bookingId.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // Cached contexts close at JVM exit, after the containers stopped: a running OutboxRelay
        // must give up on the dead database quickly instead of the default 30 s.
        "spring.datasource.hikari.connection-timeout=2000",
        "ticketflow.security.jwt.secret=" + BookingIT.JWT_SECRET,
        "ticketflow.security.jwt.issuer=" + BookingIT.JWT_ISSUER,
        "ticketflow.security.jwt.ttl-minutes=15"
})
@ActiveProfiles("stub-catalog")
@Testcontainers
class BookingIT {

    static final String JWT_SECRET = "integration-test-secret-with-32-plus-chars";
    static final String JWT_ISSUER = "ticketflow-test";
    private static final String BOOKINGS = "/api/v1/bookings";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.2");

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    private final TestRestTemplate http;
    private final JdbcTemplate database;
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    BookingIT(TestRestTemplate http, JdbcTemplate database) {
        this.http = http;
        this.database = database;
    }

    @Test
    void postBookingStoresPendingAndPublishesBookingCreated() throws Exception {
        UUID attendee = UUID.randomUUID();
        UUID showId = UUID.randomUUID();
        List<UUID> seats = List.of(UUID.randomUUID(), UUID.randomUUID());
        HttpHeaders headers = headers(attendee, "ATTENDEE");
        headers.set("X-Correlation-Id", "it-walking-skeleton");

        ResponseEntity<String> created = http.exchange(BOOKINGS, HttpMethod.POST, new HttpEntity<>(Map.of(
                "showId", showId, "seatIds", seats, "paymentToken", "tok_ok"), headers), String.class);

        assertThat(created.getStatusCode().value()).isEqualTo(201);
        UUID bookingId = UUID.fromString(json.readTree(created.getBody()).get("id").asText());
        assertThat(created.getHeaders().getLocation()).hasToString(BOOKINGS + "/" + bookingId);
        assertThat(database.queryForObject("select status from bookings where id = ?", String.class, bookingId))
                .isEqualTo("PENDING");
        assertThat(database.queryForObject("select count(*) from booking_items where booking_id = ?",
                Integer.class, bookingId)).isEqualTo(2);

        ConsumerRecord<String, String> record = awaitEvent(bookingId);
        JsonNode event = json.readTree(record.value());
        assertThat(event.get("eventType").asText()).isEqualTo("BookingCreated");
        assertThat(event.get("userId").asText()).isEqualTo(attendee.toString());
        assertThat(event.get("showId").asText()).isEqualTo(showId.toString());
        assertThat(event.get("seatIds")).hasSize(2);
        assertThat(event.get("paymentToken").asText()).isEqualTo("tok_ok");
        assertThat(new String(record.headers().lastHeader("X-Correlation-Id").value(), StandardCharsets.UTF_8))
                .isEqualTo("it-walking-skeleton");
    }

    @Test
    void ownershipAndListWorkEndToEnd() throws Exception {
        UUID owner = UUID.randomUUID();
        ResponseEntity<String> created = http.exchange(BOOKINGS, HttpMethod.POST, new HttpEntity<>(Map.of(
                        "showId", UUID.randomUUID(), "seatIds", List.of(UUID.randomUUID()), "paymentToken", "tok_ok"),
                headers(owner, "ATTENDEE")), String.class);
        String path = BOOKINGS + "/" + json.readTree(created.getBody()).get("id").asText();

        assertThat(get(path, owner, "ATTENDEE").getStatusCode().value()).isEqualTo(200);
        assertThat(get(path + "/items", owner, "ATTENDEE").getStatusCode().value()).isEqualTo(200);
        assertThat(get(path, UUID.randomUUID(), "ATTENDEE").getStatusCode().value()).isEqualTo(403);
        assertThat(get(path, UUID.randomUUID(), "ADMIN").getStatusCode().value()).isEqualTo(200);
        assertThat(http.getForEntity(path, String.class).getStatusCode().value()).isEqualTo(401);

        JsonNode own = json.readTree(get(BOOKINGS + "?status=PENDING", owner, "ATTENDEE").getBody());
        assertThat(own.get("totalElements").asInt()).isEqualTo(1);
        assertThat(own.get("content").get(0).has("items")).isFalse();

        // A PENDING booking cannot be cancelled by the user yet (409).
        ResponseEntity<String> cancel = http.exchange(path + "/cancel", HttpMethod.POST,
                new HttpEntity<>(headers(owner, "ATTENDEE")), String.class);
        assertThat(cancel.getStatusCode().value()).isEqualTo(409);
    }

    private ResponseEntity<String> get(String path, UUID user, String role) {
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers(user, role)), String.class);
    }

    /** Reads booking.events from the start until the record of this booking arrives (15 s deadline). */
    private static ConsumerRecord<String, String> awaitEvent(UUID bookingId) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(Topics.BOOKING_EVENTS));
            long deadline = System.currentTimeMillis() + 15_000;
            while (System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (bookingId.toString().equals(record.key())) {
                        return record;
                    }
                }
            }
        }
        throw new AssertionError("No event with key " + bookingId + " on " + Topics.BOOKING_EVENTS);
    }

    private static HttpHeaders headers(UUID userId, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(new JwtSecurity.Issuer(new JwtProperties(JWT_SECRET, JWT_ISSUER, 15))
                .issue(userId, "user@example.test", List.of(role), Instant.now()));
        return headers;
    }
}
