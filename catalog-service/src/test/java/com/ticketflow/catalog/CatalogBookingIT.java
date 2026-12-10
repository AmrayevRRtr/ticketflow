package com.ticketflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.ticketflow.catalog.application.SeatHoldService;
import com.ticketflow.common.event.BookingCancelled;
import com.ticketflow.common.event.BookingConfirmed;
import com.ticketflow.common.event.BookingCreated;
import com.ticketflow.common.event.BookingEvent;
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
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
@Testcontainers(disabledWithoutDocker = true)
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
    private final SeatHoldService holds;

    @Autowired
    CatalogBookingIT(JdbcTemplate database, EventPublisher publisher, MeterRegistry metrics, SeatHoldService holds) {
        this.database = database;
        this.publisher = publisher;
        this.metrics = metrics;
        this.holds = holds;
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
        // The process may stop after the hold commits but before the Kafka response is sent.
        var pending = holds.hold(created).orElseThrow();
        assertThat(pending.outcome()).isEqualTo(SeatHoldService.Outcome.HELD);
        assertThat(holds.hold(created)).contains(pending);

        try (var consumer = inventoryConsumer()) {
            process(created);
            assertThat(eventsFor(consumer, created.bookingId(), 1)).singleElement().satisfies(event ->
                    assertThat(event).isInstanceOfSatisfying(SeatsHeld.class, held -> {
                        assertThat(held.bookingId()).isEqualTo(created.bookingId());
                        assertThat(held.userId()).isEqualTo(created.userId());
                        assertThat(held.showId()).isEqualTo(showId);
                        assertThat(held.seatIds()).containsExactly(firstSeat, secondSeat);
                        assertThat(held.totalMinor()).isEqualTo(created.totalMinor());
                        assertThat(held.currency()).isEqualTo(created.currency());
                        assertThat(held.paymentToken()).isEqualTo(created.paymentToken());
                        assertThat(held.occurredAt()).isEqualTo(pending.occurredAt());
                    }));
            assertThat(holds.hold(created)).isEmpty();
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

    @ParameterizedTest
    @EnumSource(BookingCancelled.Reason.class)
    void releasesOnlyTheMatchingBookingAndIgnoresReplaysAfterRelease(BookingCancelled.Reason reason) throws Exception {
        UUID showId = UUID.fromString("11111111-1111-1111-1111-111111111112");
        List<UUID> seatIds = database.queryForList("""
                select id from seats where show_id = ? order by id limit 2
                """, UUID.class, showId);
        BookingCreated created = booking(showId, seatIds);
        UUID seat = seatIds.getFirst();
        long initialVersion = seatState(seat).version();

        process(created);
        assertThat(seatState(seat)).isEqualTo(new SeatState("HELD", created.bookingId(), initialVersion + 1));

        if (reason == BookingCancelled.Reason.USER_REQUEST) {
            BookingConfirmed confirmed = confirmed(created, created.bookingId(), seatIds);
            process(confirmed);
            assertThat(seatState(seat)).isEqualTo(new SeatState("SOLD", created.bookingId(), initialVersion + 2));
            process(confirmed(created, created.bookingId(), seatIds));
            assertThat(seatState(seat)).isEqualTo(new SeatState("SOLD", created.bookingId(), initialVersion + 2));
        }

        // A fresh message with the wrong booking may not modify any of these seats.
        SeatState beforeCancellation = seatState(seat);
        var wrongReason = reason == BookingCancelled.Reason.USER_REQUEST
                ? BookingCancelled.Reason.PAYMENT_FAILED : BookingCancelled.Reason.USER_REQUEST;
        process(cancelled(created, created.bookingId(), seatIds, wrongReason));
        assertThat(seatState(seat)).isEqualTo(beforeCancellation);
        process(cancelled(created, UUID.randomUUID(), seatIds, reason));
        assertThat(seatState(seat)).isEqualTo(beforeCancellation);
        BookingCancelled cancelled = cancelled(created, created.bookingId(), seatIds, reason);
        process(cancelled);
        SeatState released = new SeatState("AVAILABLE", null, beforeCancellation.version() + 1);
        assertThat(seatIds).allSatisfy(id -> assertThat(seatState(id).status()).isEqualTo("AVAILABLE"));
        assertThat(seatState(seat)).isEqualTo(released);

        process(cancelled);
        process(created);
        assertThat(seatState(seat)).isEqualTo(released);
        assertThat(processedCount(created.messageId())).isEqualTo(1);
        assertThat(processedCount(cancelled.messageId())).isEqualTo(1);
    }

    @Test
    void transitionWithAnUnknownSeatLeavesTheWholeBookingUntouched() throws Exception {
        UUID showId = UUID.fromString("11111111-1111-1111-1111-111111111112");
        UUID seat = UUID.fromString("33333333-3333-3333-3333-333333333307");
        BookingCreated created = booking(showId, List.of(seat));

        process(created);
        SeatState held = seatState(seat);
        process(confirmed(created, created.bookingId(), List.of(seat, UUID.randomUUID())));
        assertThat(seatState(seat)).isEqualTo(held);
        process(cancelled(created, created.bookingId(), List.of(seat, UUID.randomUUID()),
                BookingCancelled.Reason.PAYMENT_FAILED));
        assertThat(seatState(seat)).isEqualTo(held);
    }

    private int processedCount(UUID messageId) {
        return database.queryForObject("""
                select count(*) from processed_messages where message_id = ? and consumer = ?
                """, Integer.class, messageId, SeatHoldService.CONSUMER);
    }

    private void process(BookingEvent event) throws Exception {
        var metadata = publisher.publish(event).get(15, TimeUnit.SECONDS).getRecordMetadata();
        var partition = new TopicPartition(metadata.topic(), metadata.partition());
        try (var admin = Admin.create(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()))) {
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                var offsets = admin.listConsumerGroupOffsets(SeatHoldService.CONSUMER)
                        .partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS);
                assertThat(offsets).containsKey(partition);
                assertThat(offsets.get(partition).offset()).isGreaterThan(metadata.offset());
            });
        }
    }

    private static BookingConfirmed confirmed(BookingCreated created, UUID bookingId, List<UUID> seats) {
        return new BookingConfirmed(UUID.randomUUID(), Instant.now(), bookingId, created.userId(), created.showId(), seats);
    }

    private static BookingCancelled cancelled(BookingCreated created, UUID bookingId, List<UUID> seats,
                                                BookingCancelled.Reason reason) {
        return new BookingCancelled(UUID.randomUUID(), Instant.now(), bookingId, created.userId(), created.showId(),
                seats, reason, false);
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
