package com.ticketflow.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.common.security.JwtProperties;
import com.ticketflow.common.security.JwtSecurity;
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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
 * The template every service copies for its Testcontainers IT (see docs/testing.md).
 * It proves that the database, Flyway, Kafka and JWT authentication work together.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ticketflow.security.jwt.secret=" + PaymentInfrastructureIT.JWT_SECRET,
        "ticketflow.security.jwt.issuer=" + PaymentInfrastructureIT.JWT_ISSUER,
        "ticketflow.security.jwt.ttl-minutes=15"
})
@Testcontainers
class PaymentInfrastructureIT {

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
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    PaymentInfrastructureIT(TestRestTemplate http, JdbcTemplate database, KafkaTemplate<String, String> kafkaTemplate) {
        this.http = http;
        this.database = database;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Test
    void flywayHasMigratedTheDatabase() {
        Integer history = database.queryForObject(
                "select count(*) from information_schema.tables where table_name = 'flyway_schema_history'",
                Integer.class);
        assertThat(history).isEqualTo(1);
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
    void protectedPathsNeedAValidToken() {
        String path = "/api/v1/payments/" + UUID.randomUUID();
        assertThat(http.getForEntity(path, String.class).getStatusCode().value()).isEqualTo(401);

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(testToken(UUID.randomUUID(), "ATTENDEE"));
        int status = http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class)
                .getStatusCode().value();
        assertThat(status).isNotEqualTo(401);
    }

    /** Signs a token with the same secret and issuer the service validates, so no identity-service is needed. */
    static String testToken(UUID userId, String role) {
        var issuer = new JwtSecurity.Issuer(new JwtProperties(JWT_SECRET, JWT_ISSUER, 15));
        return issuer.issue(userId, "user@example.test", List.of(role), Instant.now());
    }
}
