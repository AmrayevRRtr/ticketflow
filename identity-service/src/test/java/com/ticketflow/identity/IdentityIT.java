package com.ticketflow.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.ticketflow.common.security.JwtSecurity;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(classes = IdentityApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class IdentityIT {

    private static final String AUTH = "/api/v1/auth";
    private static final String USERS = "/api/v1/users";
    private static final String PASSWORD = "IntegrationPassword42";
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-00000000a001");

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final TestRestTemplate http;
    private final JwtSecurity.Issuer issuer;
    private final JdbcTemplate database;

    @Autowired
    IdentityIT(TestRestTemplate http, JwtSecurity.Issuer issuer, JdbcTemplate database) {
        this.http = http;
        this.issuer = issuer;
        this.database = database;
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
        properties.add("ticketflow.security.jwt.secret", () -> "integration-test-jwt-placeholder-32-bytes");
        properties.add("ticketflow.security.jwt.issuer", () -> "identity-integration-test");
        properties.add("ticketflow.security.jwt.ttl-minutes", () -> "15");
        properties.add("ticketflow.security.refresh.ttl-days", () -> "7");
    }

    @Test
    void registrationLoginRoleChecksAndSearchWorkAgainstPostgres() {
        String email = UUID.randomUUID() + "@example.test";
        JsonNode user = register(email);
        assertThat(user.path("roles").get(0).asText()).isEqualTo("ATTENDEE");
        assertThat(user.has("passwordHash")).isFalse();
        assertThat(send(HttpMethod.POST, AUTH + "/register", null, credentials(email), 409)
                .path("code").asText()).isEqualTo("EMAIL_EXISTS");

        String token = send(HttpMethod.POST, AUTH + "/login", null, credentials(email), 200).path("accessToken").asText();
        send(HttpMethod.GET, USERS + "/me", null, null, 401);
        assertThat(send(HttpMethod.GET, USERS + "/me", token, null, 200).path("email").asText()).isEqualTo(email);
        assertThat(send(HttpMethod.PUT, USERS + "/me", token, Map.of("displayName", "Renamed"), 200)
                .path("displayName").asText()).isEqualTo("Renamed");
        send(HttpMethod.GET, USERS, token, null, 403);

        String admin = issuer.issue(ADMIN_ID, "admin@ticketflow.test", List.of("ADMIN"), Instant.now());
        JsonNode filtered = send(HttpMethod.GET, USERS + "?email=" + email + "&role=ATTENDEE&size=1", admin, null, 200);
        assertThat(filtered.path("totalElements").asInt()).isEqualTo(1);
        assertThat(filtered.path("content").get(0).path("displayName").asText()).isEqualTo("Renamed");
        assertThat(send(HttpMethod.GET, USERS + "?page=100&size=1", admin, null, 200).path("content").isEmpty()).isTrue();

        JsonNode conflict = send(HttpMethod.PUT, USERS + "/" + ADMIN_ID + "/roles", admin,
                Map.of("roles", List.of("ATTENDEE")), 409);
        assertThat(conflict.path("code").asText()).isEqualTo("LAST_ADMIN");
        JsonNode changed = send(HttpMethod.PUT, USERS + "/" + user.path("id").asText() + "/roles", admin,
                Map.of("roles", List.of("ORGANISER")), 200);
        assertThat(changed.path("roles").get(0).asText()).isEqualTo("ORGANISER");
    }

    @Test
    void failedResponsesCommitAndLockTheAccount() {
        String email = UUID.randomUUID() + "@example.test";
        JsonNode user = register(email);
        for (int attempt = 0; attempt < 5; attempt++) {
            send(HttpMethod.POST, AUTH + "/login", null, Map.of("email", email, "password", "wrong-password"), 401);
        }
        send(HttpMethod.POST, AUTH + "/login", null, credentials(email), 423);
        String userToken = issuer.issue(UUID.fromString(user.path("id").asText()), email, List.of("ATTENDEE"), Instant.now());
        JsonNode history = send(HttpMethod.GET, USERS + "/me/logins", userToken, null, 200);
        assertThat(history.path("totalElements").asInt()).isEqualTo(6);
        assertThat(history.path("content").get(0).path("outcome").asText()).isEqualTo("ACCOUNT_LOCKED");
    }

    @Test
    void concurrentRefreshSucceedsOnceAndLogoutRevokesTheSurvivingToken() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        register(email);
        JsonNode session = send(HttpMethod.POST, AUTH + "/login", null, credentials(email), 200);
        String refresh = session.path("refreshToken").asText();
        assertThat(database.queryForObject(
                "select count(*) from identity_refresh_tokens where token_hash = ?", Long.class, refresh)).isZero();

        var first = CompletableFuture.supplyAsync(() -> refresh(refresh));
        var second = CompletableFuture.supplyAsync(() -> refresh(refresh));
        List<ResponseEntity<JsonNode>> results = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
        assertThat(results).extracting(result -> result.getStatusCode().value()).containsExactlyInAnyOrder(200, 401);

        JsonNode rotated = results.stream().filter(result -> result.getStatusCode().is2xxSuccessful()).findFirst()
                .orElseThrow().getBody();
        String access = rotated.path("accessToken").asText();
        String nextRefresh = rotated.path("refreshToken").asText();
        assertThat(nextRefresh).isNotEqualTo(refresh);
        send(HttpMethod.POST, AUTH + "/logout", access, Map.of("refreshToken", nextRefresh), 204);
        assertThat(refresh(nextRefresh).getStatusCode().value()).isEqualTo(401);
    }

    private JsonNode register(String email) {
        return send(HttpMethod.POST, AUTH + "/register", null, credentials(email), 201);
    }

    private Map<String, String> credentials(String email) {
        return Map.of("email", email, "password", PASSWORD, "displayName", "Integration user");
    }

    private ResponseEntity<JsonNode> refresh(String token) {
        return http.postForEntity(AUTH + "/refresh", Map.of("refreshToken", token), JsonNode.class);
    }

    private JsonNode send(HttpMethod method, String path, String access, Object body, int expectedStatus) {
        HttpHeaders headers = new HttpHeaders();
        if (access != null) {
            headers.setBearerAuth(access);
        }
        var result = http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertThat(result.getStatusCode().value()).as("%s %s: %s", method, path, result.getBody()).isEqualTo(expectedStatus);
        return result.getBody();
    }
}
