package com.ticketflow.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.booking.application.BookingService;
import com.ticketflow.booking.persistence.BookingStore;
import com.ticketflow.common.event.PaymentFailed;
import com.ticketflow.common.event.PaymentSucceeded;
import com.ticketflow.common.event.SeatsHoldRejected;
import com.ticketflow.common.event.TicketFlowEvent;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.kafka.EventPublisher;
import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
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
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * The whole saga listener of booking-service on real PostgreSQL and Kafka: payment and inventory
 * events move a PENDING booking, the follow-up event appears on booking.events, and a late event
 * for a booking that already left PENDING is ignored.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // Cached contexts close at JVM exit, after the containers stopped: a running OutboxRelay
        // must give up on the dead database quickly instead of the default 30 s.
        "spring.datasource.hikari.connection-timeout=2000",
        "ticketflow.security.jwt.secret=" + BookingSagaIT.JWT_SECRET,
        "ticketflow.security.jwt.issuer=" + BookingSagaIT.JWT_ISSUER,
        "ticketflow.security.jwt.ttl-minutes=15",
        // Faster retries for the DLT tests; production keeps the contract value of 1 s.
        "ticketflow.kafka.retry-interval=200ms"
})
@ActiveProfiles("stub-catalog")
@Testcontainers
class BookingSagaIT {

    static final String JWT_SECRET = "integration-test-secret-with-32-plus-chars";
    static final String JWT_ISSUER = "ticketflow-test";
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

    /** The real service, wrapped so the test can count how often the listener called it. */
    @MockitoSpyBean
    private BookingService bookings;

    /** Spied to prove that a duplicate is skipped before the booking is even loaded. */
    @MockitoSpyBean
    private BookingStore store;

    private final TestRestTemplate http;
    private final JdbcTemplate database;
    private final EventPublisher publisher;
    private final KafkaTemplate<String, String> rawKafka;
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    BookingSagaIT(TestRestTemplate http, JdbcTemplate database, EventPublisher publisher,
                  KafkaTemplate<String, String> rawKafka) {
        this.http = http;
        this.database = database;
        this.publisher = publisher;
        this.rawKafka = rawKafka;
    }

    @Test
    void aMalformedMessageOnPaymentEventsLandsInTheDlt() throws Exception {
        String key = "malformed-" + UUID.randomUUID();
        rawKafka.send(Topics.PAYMENT_EVENTS, key, "{\"eventType\":\"PaymentSucceeded\", broken").get();

        ConsumerRecord<String, String> dead = awaitRecord(Topics.deadLetterOf(Topics.PAYMENT_EVENTS), key);

        assertThat(dead.value()).isEqualTo("{\"eventType\":\"PaymentSucceeded\", broken");
        assertThat(header(dead, "kafka_dlt-exception-fqcn")).contains("DeserializationException");
        assertThat(header(dead, "kafka_dlt-original-topic")).isEqualTo(Topics.PAYMENT_EVENTS);
    }

    @Test
    void anEventThatKeepsFailingLandsInTheDltAfterTheRetries() throws Exception {
        UUID unknownBooking = UUID.randomUUID();
        publish(new PaymentSucceeded(UUID.randomUUID(), Instant.now(), unknownBooking, UUID.randomUUID(),
                10_000, "KZT"));

        ConsumerRecord<String, String> dead = awaitRecord(Topics.deadLetterOf(Topics.PAYMENT_EVENTS),
                unknownBooking.toString());

        assertThat(json.readTree(dead.value()).get("eventType").asText()).isEqualTo("PaymentSucceeded");
        assertThat(header(dead, "kafka_dlt-exception-message")).contains("was not found");
        // First attempt plus 3 retries, then the recoverer sent it to the DLT.
        verify(bookings, times(4)).confirmAfterPayment(any(), eq(unknownBooking));
    }

    @Test
    void paymentSucceededConfirmsTheBookingAndPublishesBookingConfirmed() throws Exception {
        UUID bookingId = createBooking();

        publish(new PaymentSucceeded(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(), 10_000, "KZT"));

        awaitStatus(bookingId, "CONFIRMED");
        assertThat(awaitEvent(bookingId, "BookingConfirmed").get("seatIds")).hasSize(2);

        // A late PaymentFailed for the same booking is consumed but changes nothing.
        RecordMetadata late = publish(new PaymentFailed(UUID.randomUUID(), Instant.now(), bookingId,
                UUID.randomUUID(), PaymentFailed.Reason.CARD_DECLINED));
        awaitConsumed(late);
        assertThat(status(bookingId)).isEqualTo("CONFIRMED");
    }

    @Test
    void aDuplicatedPaymentSucceededIsHandledOnlyOnce() throws Exception {
        UUID bookingId = createBooking();
        PaymentSucceeded succeeded = new PaymentSucceeded(UUID.randomUUID(), Instant.now(), bookingId,
                UUID.randomUUID(), 10_000, "KZT");

        publish(succeeded);
        RecordMetadata duplicate = publish(succeeded);
        awaitConsumed(duplicate);

        assertThat(status(bookingId)).isEqualTo("CONFIRMED");
        assertThat(database.queryForObject(
                "select count(*) from processed_messages where message_id = ? and consumer = 'booking-service'",
                Integer.class, succeeded.messageId())).isEqualTo(1);
        // The second copy stopped at processed_messages; the status check alone would have loaded the booking.
        verify(store, times(1)).findById(bookingId);
    }

    @Test
    void paymentFailedCancelsTheBookingAndPublishesBookingCancelled() throws Exception {
        UUID bookingId = createBooking();

        publish(new PaymentFailed(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(),
                PaymentFailed.Reason.CARD_DECLINED));

        awaitStatus(bookingId, "CANCELLED");
        assertThat(database.queryForObject("select cancel_reason from bookings where id = ?", String.class, bookingId))
                .isEqualTo("PAYMENT_FAILED");
        JsonNode cancelled = awaitEvent(bookingId, "BookingCancelled");
        assertThat(cancelled.get("reason").asText()).isEqualTo("PAYMENT_FAILED");
        assertThat(cancelled.get("refundEligible").asBoolean()).isFalse();
    }

    @Test
    void theOwnerCancelsAConfirmedBookingWithARefundBecauseTheShowIsFarAway() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID bookingId = createBooking(owner);
        publish(new PaymentSucceeded(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(), 10_000, "KZT"));
        awaitStatus(bookingId, "CONFIRMED");

        // The stub catalog places every show 30 days ahead, beyond the default 24 h window.
        ResponseEntity<String> response = http.exchange("/api/v1/bookings/" + bookingId + "/cancel", HttpMethod.POST,
                new HttpEntity<>(headers(owner)), String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode body = json.readTree(response.getBody());
        assertThat(body.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(body.get("refundEligible").asBoolean()).isTrue();
        assertThat(database.queryForObject("select refund_eligible from bookings where id = ?", Boolean.class,
                bookingId)).isTrue();
        JsonNode cancelled = awaitEvent(bookingId, "BookingCancelled");
        assertThat(cancelled.get("reason").asText()).isEqualTo("USER_REQUEST");
        assertThat(cancelled.get("refundEligible").asBoolean()).isTrue();
    }

    @Test
    void seatsHoldRejectedRejectsTheBookingAndALatePaymentIsIgnored() throws Exception {
        UUID bookingId = createBooking();

        publish(new SeatsHoldRejected(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(), List.of(),
                SeatsHoldRejected.Reason.SEAT_UNAVAILABLE));
        awaitStatus(bookingId, "REJECTED");

        RecordMetadata late = publish(new PaymentSucceeded(UUID.randomUUID(), Instant.now(), bookingId,
                UUID.randomUUID(), 10_000, "KZT"));
        awaitConsumed(late);
        assertThat(status(bookingId)).isEqualTo("REJECTED");
    }

    private UUID createBooking() throws Exception {
        return createBooking(UUID.randomUUID());
    }

    private UUID createBooking(UUID owner) throws Exception {
        ResponseEntity<String> created = http.exchange("/api/v1/bookings", HttpMethod.POST, new HttpEntity<>(Map.of(
                "showId", UUID.randomUUID(), "seatIds", List.of(UUID.randomUUID(), UUID.randomUUID()),
                "paymentToken", "tok_ok"), headers(owner)), String.class);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        return UUID.fromString(json.readTree(created.getBody()).get("id").asText());
    }

    private static HttpHeaders headers(UUID user) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(new JwtSecurity.Issuer(new JwtProperties(JWT_SECRET, JWT_ISSUER, 15))
                .issue(user, "user@example.test", List.of("ATTENDEE"), Instant.now()));
        return headers;
    }

    private RecordMetadata publish(TicketFlowEvent event) throws Exception {
        return publisher.publish(event).get().getRecordMetadata();
    }

    private String status(UUID bookingId) {
        return database.queryForObject("select status from bookings where id = ?", String.class, bookingId);
    }

    private void awaitStatus(UUID bookingId, String expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + DEADLINE.toMillis();
        while (!expected.equals(status(bookingId)) && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(status(bookingId)).isEqualTo(expected);
    }

    /** Waits until the booking-service group has committed an offset past this record, so it was handled. */
    private static void awaitConsumed(RecordMetadata sent) throws Exception {
        var partition = new TopicPartition(sent.topic(), sent.partition());
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()))) {
            long deadline = System.currentTimeMillis() + DEADLINE.toMillis();
            while (System.currentTimeMillis() < deadline) {
                Map<TopicPartition, OffsetAndMetadata> committed = admin.listConsumerGroupOffsets("booking-service")
                        .partitionsToOffsetAndMetadata().get();
                OffsetAndMetadata offset = committed.get(partition);
                if (offset != null && offset.offset() > sent.offset()) {
                    return;
                }
                Thread.sleep(100);
            }
        }
        throw new AssertionError("booking-service did not consume " + sent);
    }

    /** Reads a topic from the start until a record with this key arrives. */
    private static ConsumerRecord<String, String> awaitRecord(String topic, String key) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + DEADLINE.toMillis();
            while (System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (key.equals(record.key())) {
                        return record;
                    }
                }
            }
        }
        throw new AssertionError("No record with key " + key + " on " + topic);
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Reads booking.events from the start until an event of this type for this booking arrives. */
    private JsonNode awaitEvent(UUID bookingId, String eventType) throws Exception {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(Topics.BOOKING_EVENTS));
            long deadline = System.currentTimeMillis() + DEADLINE.toMillis();
            while (System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    JsonNode event = json.readTree(record.value());
                    if (bookingId.toString().equals(record.key()) && eventType.equals(event.get("eventType").asText())) {
                        return event;
                    }
                }
            }
        }
        throw new AssertionError("No " + eventType + " for booking " + bookingId);
    }
}
