package com.ticketflow.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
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
        "spring.jpa.properties.hibernate.generate_statistics=true"
})
@Testcontainers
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

    @Autowired
    PaymentIT(TestRestTemplate http, JdbcTemplate database, KafkaTemplate<String, String> kafkaTemplate,
              PaymentService payments, EntityManagerFactory entityManagerFactory) {
        this.http = http;
        this.database = database;
        this.kafkaTemplate = kafkaTemplate;
        this.payments = payments;
        this.entityManagerFactory = entityManagerFactory;
    }

    @Test
    void flywayHasCreatedThePaymentTables() {
        Integer tables = database.queryForObject("""
                select count(*) from information_schema.tables
                where table_name in ('flyway_schema_history', 'payments', 'payment_attempts')
                """, Integer.class);
        assertThat(tables).isEqualTo(3);
    }

    @Test
    void kafkaRoundTripWorks() throws Exception {
        String topic = "it-" + UUID.randomUUID();
        kafkaTemplate.send(topic, "key", "hello").get();

        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            List<ConsumerRecord<String, String>> records = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 15_000;
            while (records.isEmpty() && System.currentTimeMillis() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(records::add);
            }
            assertThat(records).extracting(ConsumerRecord::value).containsExactly("hello");
        }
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

        Payment first = payments.charge(command);
        Payment second = payments.charge(command);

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

    private Payment charge(UUID owner, String token) {
        return payments.charge(new ChargeCommand(UUID.randomUUID(), owner, new Money(12_500, "KZT"), token));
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
