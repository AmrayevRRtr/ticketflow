package com.ticketflow.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.common.event.PaymentSucceeded;
import com.ticketflow.common.event.SeatsHoldRejected;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.kafka.EventPublisher;
import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
 * Booking side of "parallel bookings of the same seat" (phase 2, done together with member C).
 *
 * <p>booking-service does not lock seats: the quote is not a reservation, so all parallel POSTs
 * succeed as PENDING. The seat is decided later, in catalog-service, where the Seat @Version lets
 * exactly one hold win (that half is tested in catalog-service by C). Here the test plays catalog
 * and payment with that outcome (one SeatsHeld + PaymentSucceeded, the rest SeatsHoldRejected)
 * and proves that booking-service ends with exactly one CONFIRMED booking and the others REJECTED.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // Cached contexts close at JVM exit, after the containers stopped: a running OutboxRelay
        // must give up on the dead database quickly instead of the default 30 s.
        "spring.datasource.hikari.connection-timeout=2000",
        "ticketflow.security.jwt.secret=" + SameSeatBookingIT.JWT_SECRET,
        "ticketflow.security.jwt.issuer=" + SameSeatBookingIT.JWT_ISSUER,
        "ticketflow.security.jwt.ttl-minutes=15"
})
@ActiveProfiles("stub-catalog")
@Testcontainers
class SameSeatBookingIT {

    static final String JWT_SECRET = "integration-test-secret-with-32-plus-chars";
    static final String JWT_ISSUER = "ticketflow-test";
    private static final int ATTENDEES = 5;
    private static final Duration DEADLINE = Duration.ofSeconds(20);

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
    private final EventPublisher publisher;
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    SameSeatBookingIT(TestRestTemplate http, JdbcTemplate database, EventPublisher publisher) {
        this.http = http;
        this.database = database;
        this.publisher = publisher;
    }

    @Test
    void parallelBookingsOfOneSeatEndWithOneConfirmedAndTheRestRejected() throws Exception {
        UUID showId = UUID.randomUUID();
        UUID seatId = UUID.randomUUID();

        List<UUID> bookingIds = bookInParallel(showId, seatId);

        // booking-service accepted every request: seats are only held later by catalog.
        assertThat(bookingIds).hasSize(ATTENDEES).doesNotHaveDuplicates();
        assertThat(statuses(bookingIds)).containsOnly("PENDING");

        // Play catalog: it handles BookingCreated one by one, the first one holds the seat.
        UUID winner = firstBookingCreated(Set.copyOf(bookingIds));
        for (UUID loser : bookingIds) {
            if (!loser.equals(winner)) {
                publisher.publish(new SeatsHoldRejected(UUID.randomUUID(), Instant.now(), loser, showId,
                        List.of(seatId), SeatsHoldRejected.Reason.SEAT_UNAVAILABLE)).get();
            }
        }
        // Play payment: only the winner was charged.
        publisher.publish(new PaymentSucceeded(UUID.randomUUID(), Instant.now(), winner, UUID.randomUUID(),
                5_000, "KZT")).get();

        awaitNoPending(bookingIds);
        assertThat(database.queryForList("select id from bookings where status = 'CONFIRMED' and id in ("
                + placeholders(bookingIds) + ")", UUID.class, bookingIds.toArray()))
                .containsExactly(winner);
        assertThat(statuses(bookingIds)).filteredOn("REJECTED"::equals).hasSize(ATTENDEES - 1);
    }

    /** All attendees press "book" at the same moment (a latch releases the threads together). */
    private List<UUID> bookInParallel(UUID showId, UUID seatId) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(ATTENDEES);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<ResponseEntity<String>>> calls = new ArrayList<>();
            for (int i = 0; i < ATTENDEES; i++) {
                HttpHeaders headers = attendee();
                calls.add(pool.submit(() -> {
                    start.await();
                    return http.exchange("/api/v1/bookings", HttpMethod.POST, new HttpEntity<>(Map.of(
                            "showId", showId, "seatIds", List.of(seatId), "paymentToken", "tok_ok"), headers),
                            String.class);
                }));
            }
            start.countDown();
            List<UUID> ids = new ArrayList<>();
            for (Future<ResponseEntity<String>> call : calls) {
                ResponseEntity<String> response = call.get();
                assertThat(response.getStatusCode().value()).isEqualTo(201);
                ids.add(UUID.fromString(json.readTree(response.getBody()).get("id").asText()));
            }
            return ids;
        } finally {
            pool.shutdownNow();
        }
    }

    /** The booking whose BookingCreated a catalog consumer would see first. */
    private UUID firstBookingCreated(Set<UUID> ours) throws Exception {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-catalog-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(Topics.BOOKING_EVENTS));
            long deadline = System.currentTimeMillis() + DEADLINE.toMillis();
            while (System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    JsonNode event = json.readTree(record.value());
                    UUID bookingId = UUID.fromString(event.get("bookingId").asText());
                    if ("BookingCreated".equals(event.get("eventType").asText()) && ours.contains(bookingId)) {
                        return bookingId;
                    }
                }
            }
        }
        throw new AssertionError("No BookingCreated for the parallel bookings");
    }

    private void awaitNoPending(List<UUID> bookingIds) throws InterruptedException {
        long deadline = System.currentTimeMillis() + DEADLINE.toMillis();
        while (statuses(bookingIds).contains("PENDING") && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(statuses(bookingIds)).doesNotContain("PENDING");
    }

    private List<String> statuses(List<UUID> bookingIds) {
        return database.queryForList("select status from bookings where id in (" + placeholders(bookingIds) + ")",
                String.class, bookingIds.toArray());
    }

    private static String placeholders(List<UUID> ids) {
        return String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
    }

    private static HttpHeaders attendee() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(new JwtSecurity.Issuer(new JwtProperties(JWT_SECRET, JWT_ISSUER, 15))
                .issue(UUID.randomUUID(), "user@example.test", List.of("ATTENDEE"), Instant.now()));
        return headers;
    }
}
