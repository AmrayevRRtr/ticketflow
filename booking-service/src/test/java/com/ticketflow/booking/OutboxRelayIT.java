package com.ticketflow.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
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
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * The transactional outbox survives a Kafka outage: with the broker paused a booking is still
 * created (201) and its BookingCreated waits in outbox_events; once Kafka is back, OutboxRelay
 * delivers it and marks the row published.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // Cached contexts close at JVM exit, after the containers stopped: a running OutboxRelay
        // must give up on the dead database quickly instead of the default 30 s.
        "spring.datasource.hikari.connection-timeout=2000",
        "ticketflow.security.jwt.secret=" + OutboxRelayIT.JWT_SECRET,
        "ticketflow.security.jwt.issuer=" + OutboxRelayIT.JWT_ISSUER,
        "ticketflow.security.jwt.ttl-minutes=15"
})
@ActiveProfiles("stub-catalog")
@Testcontainers
class OutboxRelayIT {

    static final String JWT_SECRET = "integration-test-secret-with-32-plus-chars";
    static final String JWT_ISSUER = "ticketflow-test";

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
    OutboxRelayIT(TestRestTemplate http, JdbcTemplate database) {
        this.http = http;
        this.database = database;
    }

    @Test
    void anEventWrittenWhileKafkaIsDownIsDeliveredWhenItReturns() throws Exception {
        UUID bookingId;
        pauseKafka(true);
        try {
            bookingId = createBooking();

            // Several relay runs (every 500 ms) fail meanwhile; the row must still wait for Kafka.
            Thread.sleep(3_000);
            assertThat(outboxRows(bookingId, "published_at is null")).isEqualTo(1);
        } finally {
            pauseKafka(false);
        }

        JsonNode created = awaitBookingCreated(bookingId);
        assertThat(created.get("seatIds")).hasSize(2);
        awaitPublished(bookingId);
    }

    private static void pauseKafka(boolean pause) {
        var docker = DockerClientFactory.instance().client();
        if (pause) {
            docker.pauseContainerCmd(kafka.getContainerId()).exec();
        } else {
            docker.unpauseContainerCmd(kafka.getContainerId()).exec();
        }
    }

    private UUID createBooking() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(new JwtSecurity.Issuer(new JwtProperties(JWT_SECRET, JWT_ISSUER, 15))
                .issue(UUID.randomUUID(), "user@example.test", List.of("ATTENDEE"), Instant.now()));
        ResponseEntity<String> created = http.exchange("/api/v1/bookings", HttpMethod.POST, new HttpEntity<>(Map.of(
                "showId", UUID.randomUUID(), "seatIds", List.of(UUID.randomUUID(), UUID.randomUUID()),
                "paymentToken", "tok_ok"), headers), String.class);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        return UUID.fromString(json.readTree(created.getBody()).get("id").asText());
    }

    private int outboxRows(UUID bookingId, String condition) {
        return database.queryForObject("select count(*) from outbox_events where message_key = ? and " + condition,
                Integer.class, bookingId.toString());
    }

    private void awaitPublished(UUID bookingId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000;
        while (outboxRows(bookingId, "published_at is not null") == 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(200);
        }
        assertThat(outboxRows(bookingId, "published_at is not null")).isEqualTo(1);
    }

    /** Reads booking.events from the start until BookingCreated for this booking arrives. */
    private JsonNode awaitBookingCreated(UUID bookingId) throws Exception {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(Topics.BOOKING_EVENTS));
            long deadline = System.currentTimeMillis() + Duration.ofSeconds(60).toMillis();
            while (System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    JsonNode event = json.readTree(record.value());
                    if (bookingId.toString().equals(record.key())
                            && "BookingCreated".equals(event.get("eventType").asText())) {
                        return event;
                    }
                }
            }
        }
        throw new AssertionError("No BookingCreated for booking " + bookingId);
    }
}
