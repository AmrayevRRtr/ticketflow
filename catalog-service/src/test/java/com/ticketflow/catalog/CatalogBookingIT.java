package com.ticketflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.ticketflow.common.event.BookingCreated;
import com.ticketflow.common.event.EventJson;
import com.ticketflow.common.event.SeatsHeld;
import com.ticketflow.common.event.SeatsHoldRejected;
import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.kafka.EventPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

@SpringBootTest(properties = {
        "ticketflow.security.jwt.secret=catalog-integration-test-placeholder-secret",
        "ticketflow.security.jwt.issuer=ticketflow-catalog-it",
        "ticketflow.security.jwt.ttl-minutes=15",
        "ticketflow.kafka.retry-interval=200ms"
})
@ActiveProfiles("test")
@AutoConfigureObservability(tracing = false)
@Testcontainers
class CatalogBookingIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.2");

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    private final JdbcTemplate database;
    private final EventPublisher publisher;
    private final MeterRegistry metrics;

    @Autowired
    CatalogBookingIT(JdbcTemplate database, EventPublisher publisher, MeterRegistry metrics) {
        this.database = database;
        this.publisher = publisher;
        this.metrics = metrics;
    }

    @Test
    void holdsAllSeatsOnceAndRejectsAnOverlappingBookingWithoutHoldingItsFreeSeat() throws Exception {
        UUID showId = database.queryForObject("""
                select id from shows where status = 'PUBLISHED' order by id limit 1
                """, UUID.class);
        List<UUID> available = database.queryForList("""
                select id from seats where show_id = ? and status = 'AVAILABLE' order by id limit 3
                """, UUID.class, showId);
        assertThat(available).hasSize(3);
        UUID firstSeat = available.get(0);
        UUID secondSeat = available.get(1);
        UUID freeSeat = available.get(2);
        SeatState firstBefore = seatState(firstSeat);
        SeatState secondBefore = seatState(secondSeat);
        SeatState freeBefore = seatState(freeSeat);
        double countBefore = seatsHeldCount();

        BookingCreated created = booking(showId, List.of(firstSeat, secondSeat));
        try (var consumer = inventoryConsumer()) {
            publisher.publish(created).get(15, TimeUnit.SECONDS);
            publisher.publish(created).get(15, TimeUnit.SECONDS);
            List<TicketFlowEvent> responses = eventsFor(consumer, created.bookingId(), 2);

            assertThat(responses).hasSize(2).allSatisfy(event ->
                    assertThat(event).isInstanceOfSatisfying(SeatsHeld.class, held -> {
                        assertThat(held.bookingId()).isEqualTo(created.bookingId());
                        assertThat(held.userId()).isEqualTo(created.userId());
                        assertThat(held.showId()).isEqualTo(showId);
                        assertThat(held.seatIds()).containsExactly(firstSeat, secondSeat);
                        assertThat(held.totalMinor()).isEqualTo(created.totalMinor());
                        assertThat(held.currency()).isEqualTo(created.currency());
                        assertThat(held.paymentToken()).isEqualTo(created.paymentToken());
                    }));
            assertThat(responses.get(0).messageId()).isEqualTo(responses.get(1).messageId());
            assertThat(seatState(firstSeat)).isEqualTo(new SeatState("HELD", created.bookingId(),
                    firstBefore.version() + 1));
            assertThat(seatState(secondSeat)).isEqualTo(new SeatState("HELD", created.bookingId(),
                    secondBefore.version() + 1));
            assertThat(seatsHeldCount()).isEqualTo(countBefore + 2);

            BookingCreated overlapping = booking(showId, List.of(freeSeat, firstSeat));
            publisher.publish(overlapping).get(15, TimeUnit.SECONDS);
            assertThat(eventsFor(consumer, overlapping.bookingId(), 1)).singleElement().satisfies(event ->
                    assertThat(event).isInstanceOfSatisfying(SeatsHoldRejected.class, rejected -> {
                        assertThat(rejected.reason()).isEqualTo(SeatsHoldRejected.Reason.SEAT_UNAVAILABLE);
                        assertThat(rejected.showId()).isEqualTo(showId);
                        assertThat(rejected.seatIds()).containsExactly(freeSeat, firstSeat);
                    }));
            assertThat(seatState(freeSeat)).isEqualTo(freeBefore);
            assertThat(seatsHeldCount()).isEqualTo(countBefore + 2);
        }
    }

    private static KafkaConsumer<String, String> inventoryConsumer() {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "catalog-it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer());
        consumer.subscribe(List.of(Topics.INVENTORY_EVENTS));
        return consumer;
    }

    private static List<TicketFlowEvent> eventsFor(KafkaConsumer<String, String> consumer, UUID bookingId, int expected)
            throws JsonProcessingException {
        List<TicketFlowEvent> events = new ArrayList<>();
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (events.size() < expected && System.nanoTime() < deadline) {
            for (var record : consumer.poll(Duration.ofMillis(500))) {
                if (bookingId.toString().equals(record.key())) {
                    events.add(EventJson.mapper().readValue(record.value(), TicketFlowEvent.class));
                }
            }
        }
        return events;
    }

    private SeatState seatState(UUID seatId) {
        return database.queryForObject("select status, booking_id, version from seats where id = ?",
                (result, row) -> new SeatState(result.getString("status"),
                        result.getObject("booking_id", UUID.class), result.getLong("version")), seatId);
    }

    private double seatsHeldCount() {
        return metrics.get("seats.held").counter().count();
    }

    private static BookingCreated booking(UUID showId, List<UUID> seats) {
        return new BookingCreated(UUID.randomUUID(), Instant.now(), UUID.randomUUID(), UUID.randomUUID(),
                showId, seats, 20_000, "KZT", "tok_ok");
    }

    private record SeatState(String status, UUID bookingId, long version) {
    }
}
