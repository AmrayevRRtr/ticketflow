# Testing

- **Naming.** `*Test` = unit and slice tests (JUnit 5, Mockito, `@WebMvcTest`), run by surefire in `mvn test`. `*IT` = Testcontainers integration tests, run by failsafe in `mvn verify`. Docker must be running for `*IT`.
- **Run.** `mvn verify` from the root, or `mvn -pl payment-service -am verify` for one service. Failsafe uses `target/classes`, so the Boot repackaging does not hide classes.
- **Template.** Copy [PaymentIT](../payment-service/src/test/java/com/ticketflow/payment/PaymentIT.java). Test dependencies: `spring-boot-testcontainers`, `spring-security-test`, `org.testcontainers:junit-jupiter`, `postgresql`, `kafka`.
- **PostgreSQL.** `@Container @ServiceConnection static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");` Boot points the datasource at it.
- **Kafka.** `@Container static final KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.2");` plus `@DynamicPropertySource` that adds `spring.kafka.bootstrap-servers` = `kafka::getBootstrapServers`. Same image as Compose.
- **Schema.** Flyway runs your real migrations on startup and `ddl-auto=validate` checks the entities, so the IT also tests the migrations. Never create tables in a test.
- **JWT.** Set `ticketflow.security.jwt.secret` (32+ chars), `.issuer` and `.ttl-minutes` in `@SpringBootTest(properties = ...)`. Sign a token with `new JwtSecurity.Issuer(new JwtProperties(secret, issuer, 15)).issue(userId, email, List.of("ATTENDEE"), Instant.now())` and send it as `Authorization: Bearer`. No identity-service needed.
- **Metrics.** Boot turns metric export off in tests; add `@AutoConfigureObservability(tracing = false)` to assert on `/actuator/prometheus`.
- **Slice tests.** `@WebMvcTest(YourController.class)` + `@Import({ServletSecurityAutoConfiguration.class, ProblemDetailAdvice.class})`, JWT properties as above, `@MockitoBean` for the application service, and `.with(jwt().jwt(t -> t.subject(id)).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))`. Assert 401 without a token and 403 with the wrong role.
- **Rules.** Constructor injection in tests too. One IT class per service is enough; keep business rules in fast domain unit tests. Use unique ids per test instead of cleaning tables; poll with a deadline instead of `Thread.sleep` for Kafka.
