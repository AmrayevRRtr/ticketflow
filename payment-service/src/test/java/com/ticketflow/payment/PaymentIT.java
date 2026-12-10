package com.ticketflow.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.ticketflow.common.event.BookingCancelled;
import com.ticketflow.common.event.SeatsHeld;
import com.ticketflow.common.event.Topics;
import com.ticketflow.common.kafka.EventPublisher;
import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
import com.ticketflow.payment.application.ChargeCommand;
import com.ticketflow.payment.application.PaymentService;
import com.ticketflow.payment.domain.Money;
import com.ticketflow.payment.domain.Payment;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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
import org.apache.kafka.common.serialization.StringDeserializer;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * The Testcontainers IT of payment-service and the template the other services copy (docs/testing.md):
 * PostgreSQL through @ServiceConnection, Kafka through KafkaContainer + @DynamicPropertySource,
 * the real Flyway schema and a locally signed JWT.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ticketflow.security.jwt.secret=" + PaymentIT.JWT_SECRET,
        "ticketflow.security.jwt.issuer=" + PaymentIT.JWT_ISSUER,
        "ticketflow.security.jwt.ttl-minutes=15",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "ticketflow.kafka.retry-interval=200ms"
})
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureObservability(tracing = false)
class PaymentIT {

    static final String JWT_SECRET = "integration-test-secret-with-32-plus-chars";
    static final String JWT_ISSUER = "ticketflow-test";
    private static final String PAYMENTS = "/api/v1/payments";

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
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final PaymentService payments;
    private final EntityManagerFactory entityManagerFactory;
    private final EventPublisher publisher;

    @Autowired
    PaymentIT(TestRestTemplate http, JdbcTemplate database, KafkaTemplate<String, String> kafkaTemplate,
              PaymentService payments, EntityManagerFactory entityManagerFactory, EventPublisher publisher) {
        this.http = http;
        this.database = database;
        this.kafkaTemplate = kafkaTemplate;
        this.payments = payments;
        this.entityManagerFactory = entityManagerFactory;
        this.publisher = publisher;
    }

    @Test
    void flywayHasCreatedThePaymentTables() {
        Integer tables = database.queryForObject("""
                select count(*) from information_schema.tables
                where table_name in ('flyway_schema_history', 'payments', 'payment_attempts', 'processed_messages')
                """, Integer.class);
        assertThat(tables).isEqualTo(4);
    }

    @Test
    void seatsHeldWithTokOkPublishesPaymentSucceededAndCancellationRefunds() throws Exception {
        UUID bookingId = UUID.randomUUID();
        publisher.publish(seatsHeld(bookingId, "tok_ok")).get();

        assertThat(single(eventsFor(Topics.PAYMENT_EVENTS, bookingId, 1)))
                .contains("\"eventType\":\"PaymentSucceeded\"", "\"totalMinor\":40000");
        awaitStatus(bookingId, "SUCCEEDED");

        publisher.publish(cancelled(bookingId, BookingCancelled.Reason.USER_REQUEST, true)).get();
        awaitStatus(bookingId, "REFUNDED");
    }

    @Test
    void notEligibleCancelKeepsThePaymentSucceeded() throws Exception {
        UUID bookingId = UUID.randomUUID();
        publisher.publish(seatsHeld(bookingId, "tok_ok")).get();
        awaitStatus(bookingId, "SUCCEEDED");

        awaitConsumed(publisher.publish(cancelled(bookingId, BookingCancelled.Reason.USER_REQUEST, false)).get());

        assertThat(status(bookingId)).isEqualTo("SUCCEEDED");
    }

    @Test
    void aDuplicatedEligibleCancelRefundsOnce() throws Exception {
        UUID bookingId = UUID.randomUUID();
        publisher.publish(seatsHeld(bookingId, "tok_ok")).get();
        awaitStatus(bookingId, "SUCCEEDED");

        BookingCancelled cancel = cancelled(bookingId, BookingCancelled.Reason.USER_REQUEST, true);
        publisher.publish(cancel).get();
        awaitConsumed(publisher.publish(cancel).get());

        assertThat(status(bookingId)).isEqualTo("REFUNDED");
        assertThat(database.queryForObject("select version from payments where booking_id = ?", Long.class, bookingId))
                .as("one update after the insert").isEqualTo(1L);
        assertThat(processedRows(cancel.messageId())).isEqualTo(1L);
    }

    @Test
    void paymentFailedCancelIsIgnored() throws Exception {
        UUID bookingId = UUID.randomUUID();
        publisher.publish(seatsHeld(bookingId, "tok_declined")).get();
        awaitStatus(bookingId, "FAILED");

        awaitConsumed(publisher.publish(cancelled(bookingId, BookingCancelled.Reason.PAYMENT_FAILED, false)).get());

        assertThat(status(bookingId)).isEqualTo("FAILED");
    }

    @Test
    void tokDeclinedFailsAfterOneAttempt() throws Exception {
        UUID bookingId = UUID.randomUUID();
        publisher.publish(seatsHeld(bookingId, "tok_declined")).get();

        assertThat(single(eventsFor(Topics.PAYMENT_EVENTS, bookingId, 1)))
                .contains("\"eventType\":\"PaymentFailed\"", "\"reason\":\"CARD_DECLINED\"");
        awaitStatus(bookingId, "FAILED");
        assertThat(attemptCount(bookingId)).isEqualTo(1);
    }

    @Test
    void tokFlakyIsRetriedAndSucceedsOnTheThirdAttempt() throws Exception {
        UUID bookingId = UUID.randomUUID();
        publisher.publish(seatsHeld(bookingId, "tok_flaky")).get();

        assertThat(single(eventsFor(Topics.PAYMENT_EVENTS, bookingId, 1))).contains("PaymentSucceeded");
        assertThat(attemptCount(bookingId)).isEqualTo(3);
    }

    @Test
    void aDuplicatedSeatsHeldCreatesOnePaymentAndRepublishesTheSameMessageId() throws Exception {
        UUID bookingId = UUID.randomUUID();
        SeatsHeld event = seatsHeld(bookingId, "tok_ok");
        publisher.publish(event).get();
        publisher.publish(event).get();

        List<String> results = eventsFor(Topics.PAYMENT_EVENTS, bookingId, 2);
        assertThat(results).hasSize(2);
        assertThat(messageId(results.get(0))).isEqualTo(messageId(results.get(1)));
        assertThat(processedRows(event.messageId())).isEqualTo(1L);
        assertThat(database.queryForObject("select count(*) from payments where booking_id = ?", Long.class, bookingId))
                .isEqualTo(1L);
    }

    @Test
    void malformedJsonGoesStraightToTheDeadLetterTopic() throws Exception {
        UUID key = UUID.randomUUID();
        kafkaTemplate.send(Topics.INVENTORY_EVENTS, key.toString(), "{not json").get();

        assertThat(single(eventsFor(Topics.INVENTORY_EVENTS_DLT, key, 1))).isEqualTo("{not json");
    }

    @Test
    void ownerReadsAndAdminRefundsOnce() {
        UUID owner = UUID.randomUUID();
        Payment payment = charge(owner, "tok_ok");
        String ownerToken = testToken(owner, "ATTENDEE");
        String adminToken = testToken(UUID.randomUUID(), "ADMIN");

        assertThat(send(HttpMethod.GET, PAYMENTS + "/" + payment.getId(), null, null, 401).path("code").asText())
                .isEqualTo("UNAUTHORIZED");
        assertThat(send(HttpMethod.GET, PAYMENTS + "/" + payment.getId(), ownerToken, null, 200)
                .path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(send(HttpMethod.GET, PAYMENTS + "/by-booking/" + payment.getBookingId(), ownerToken, null, 200)
                .path("id").asText()).isEqualTo(payment.getId().toString());
        send(HttpMethod.GET, PAYMENTS + "/" + payment.getId(), testToken(UUID.randomUUID(), "ATTENDEE"), null, 403);
        send(HttpMethod.GET, PAYMENTS + "/" + UUID.randomUUID(), adminToken, null, 404);

        Map<String, String> reason = Map.of("reason", "Show cancelled");
        send(HttpMethod.POST, PAYMENTS + "/" + payment.getId() + "/refund", ownerToken, reason, 403);
        assertThat(send(HttpMethod.POST, PAYMENTS + "/" + payment.getId() + "/refund", adminToken, reason, 200)
                .path("status").asText()).isEqualTo("REFUNDED");
        assertThat(send(HttpMethod.POST, PAYMENTS + "/" + payment.getId() + "/refund", adminToken, reason, 409)
                .path("code").asText()).isEqualTo("CONFLICT");
        assertThat(database.queryForObject("select version from payments where id = ?", Long.class, payment.getId()))
                .isEqualTo(1L);
    }

    @Test
    void flakyTokenStoresEveryAttemptAndDeclinedTokenFails() {
        UUID owner = UUID.randomUUID();
        Payment flaky = charge(owner, "tok_flaky");
        Payment declined = charge(owner, "tok_declined");
        String token = testToken(owner, "ATTENDEE");

        JsonNode attempts = send(HttpMethod.GET, PAYMENTS + "/" + flaky.getId() + "/attempts", token, null, 200);
        assertThat(attempts).hasSize(3);
        assertThat(attempts.get(0).path("failureReason").asText()).isEqualTo("PROVIDER_ERROR");
        assertThat(attempts.get(2).path("approved").asBoolean()).isTrue();

        JsonNode failed = send(HttpMethod.GET, PAYMENTS + "/" + declined.getId(), token, null, 200);
        assertThat(failed.path("status").asText()).isEqualTo("FAILED");
        assertThat(failed.path("failureReason").asText()).isEqualTo("CARD_DECLINED");

        String metrics = http.getForObject("/actuator/prometheus", String.class);
        assertThat(metrics).contains("payments_processed_total{application=\"payment-service\",result=\"failed\"}");
    }

    @Test
    void theSameBookingIsChargedOnlyOnce() {
        UUID bookingId = UUID.randomUUID();
        var command = new ChargeCommand(bookingId, UUID.randomUUID(), new Money(5_000, "KZT"), "tok_ok");

        Payment first = payments.charge(UUID.randomUUID(), command);
        Payment second = payments.charge(UUID.randomUUID(), command);

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(database.queryForObject("select count(*) from payments where booking_id = ?", Long.class, bookingId))
                .isEqualTo(1L);
    }

    @Test
    void searchIsScopedFilteredAndFreeOfNPlusOne() {
        UUID owner = UUID.randomUUID();
        charge(owner, "tok_ok");
        charge(owner, "tok_flaky");
        charge(owner, "tok_declined");
        charge(UUID.randomUUID(), "tok_ok");
        String token = testToken(owner, "ATTENDEE");

        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        JsonNode all = send(HttpMethod.GET, PAYMENTS + "?size=10", token, null, 200);
        long statements = statistics.getPrepareStatementCount();

        assertThat(all.path("totalElements").asInt()).as("only own payments").isEqualTo(3);
        assertThat(statements).as("count + page of ids + payments with attempts").isLessThanOrEqualTo(3);
        assertThat(send(HttpMethod.GET, PAYMENTS + "?status=SUCCEEDED", token, null, 200)
                .path("totalElements").asInt()).isEqualTo(2);
        assertThat(send(HttpMethod.GET, PAYMENTS + "?from=2999-01-01T00:00:00Z", token, null, 200)
                .path("totalElements").asInt()).isZero();

        JsonNode stats = send(HttpMethod.GET, PAYMENTS + "/stats", testToken(owner, "ADMIN"), null, 200);
        assertThat(stats.findValuesAsText("status")).contains("SUCCEEDED", "FAILED");
    }

    private static SeatsHeld seatsHeld(UUID bookingId, String token) {
        return new SeatsHeld(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(), UUID.randomUUID(),
                List.of(UUID.randomUUID()), 40_000, "KZT", token);
    }

    /** Reads a topic from the beginning until it has the expected number of records with this key (or 30 s pass). */
    private List<String> eventsFor(String topic, UUID key, int expected) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        List<String> values = new ArrayList<>();
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + 30_000;
            while (values.size() < expected && System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (key.toString().equals(record.key())) {
                        values.add(record.value());
                    }
                }
            }
        }
        return values;
    }

    private static String single(List<String> values) {
        assertThat(values).hasSize(1);
        return values.get(0);
    }

    private static String messageId(String json) {
        return json.replaceAll(".*\"messageId\":\"([^\"]+)\".*", "$1");
    }

    private static BookingCancelled cancelled(UUID bookingId, BookingCancelled.Reason reason, boolean refundEligible) {
        return new BookingCancelled(UUID.randomUUID(), Instant.now(), bookingId, UUID.randomUUID(), UUID.randomUUID(),
                List.of(), reason, refundEligible);
    }

    /** Rows the IdempotentHandler wrote for this message (one, however often it arrived). */
    private long processedRows(UUID messageId) {
        return database.queryForObject(
                "select count(*) from processed_messages where message_id = ? and consumer = 'payment-service'",
                Long.class, messageId);
    }

    private String status(UUID bookingId) {
        return database.queryForObject("select status from payments where booking_id = ?", String.class, bookingId);
    }

    /**
     * Waits until the payment-service consumer group has committed an offset past this record,
     * so a test can assert that an event was handled even when handling changes nothing.
     */
    private void awaitConsumed(SendResult<Object, Object> sent) throws Exception {
        RecordMetadata record = sent.getRecordMetadata();
        TopicPartition partition = new TopicPartition(record.topic(), record.partition());
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()))) {
            long deadline = System.currentTimeMillis() + 30_000;
            while (System.currentTimeMillis() < deadline) {
                OffsetAndMetadata committed = admin.listConsumerGroupOffsets("payment-service")
                        .partitionsToOffsetAndMetadata().get().get(partition);
                if (committed != null && committed.offset() > record.offset()) {
                    return;
                }
                Thread.sleep(200);
            }
        }
        throw new AssertionError("payment-service did not consume " + partition + "@" + record.offset());
    }

    /** Polls the database instead of sleeping; fails after 30 s. */
    private void awaitStatus(UUID bookingId, String expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000;
        String status = null;
        while (System.currentTimeMillis() < deadline) {
            List<String> rows = database.queryForList("select status from payments where booking_id = ?",
                    String.class, bookingId);
            status = rows.isEmpty() ? null : rows.get(0);
            if (expected.equals(status)) {
                return;
            }
            Thread.sleep(200);
        }
        assertThat(status).as("payment status of booking %s", bookingId).isEqualTo(expected);
    }

    private long attemptCount(UUID bookingId) {
        return database.queryForObject("""
                select count(*) from payment_attempts a join payments p on p.id = a.payment_id
                where p.booking_id = ?
                """, Long.class, bookingId);
    }

    private Payment charge(UUID owner, String token) {
        return payments.charge(UUID.randomUUID(), new ChargeCommand(UUID.randomUUID(), owner, new Money(12_500, "KZT"), token));
    }

    private JsonNode send(HttpMethod method, String path, String token, Object body, int expectedStatus) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        var response = http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertThat(response.getStatusCode().value()).as("%s %s: %s", method, path, response.getBody())
                .isEqualTo(expectedStatus);
        return response.getBody();
    }

    /** Signs a token with the same secret and issuer the service validates, so no identity-service is needed. */
    static String testToken(UUID userId, String role) {
        var issuer = new JwtSecurity.Issuer(new JwtProperties(JWT_SECRET, JWT_ISSUER, 15));
        return issuer.issue(userId, "user@example.test", List.of(role), Instant.now());
    }
}
