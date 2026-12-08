# TicketFlow service contract, version 1.5

Agreed by the whole team. It describes ports, REST endpoints, Kafka events, roles and environment variables for all four services. Changes go through a pull request approved by all four members.

## 0. Team

| Member | GitHub | Role | Service | Cross-cutting area |
| --- | --- | --- | --- | --- |
| Rakhmatulin Dilshat | rDilshat | A, Security lead | identity-service | JWT issuing and validation, gateway auth filter, role and ownership rules in all services |
| Bashar Darya | dariabashar | B, Integration lead | booking-service | Kafka topics and event contracts, the business flow and its compensation, dead-letter handling |
| Azimbay Zhanel | zhnelka | C, Platform lead | catalog-service | Maven parent and common module, API gateway, Dockerfiles, Docker Compose |
| Amrayev Ruslan | AmrayevRRtr | D, Quality lead | payment-service | Testcontainers test setup, Actuator and Prometheus metrics, logging format with correlation id |

## 1. Modules, ports, databases

| Module | Owner | Dev port | In Docker | Database |
| --- | --- | --- | --- | --- |
| gateway | C | 8080 | published on host 8080 | none |
| identity-service | A | 8081 | internal 8080 | identity_db |
| catalog-service | C | 8082 | internal 8080 | catalog_db |
| booking-service | B | 8083 | internal 8080 | booking_db |
| payment-service | D | 8084 | internal 8080 | payment_db |

Infrastructure (docker-compose.yml): one postgres container (infra/postgres/init.sql creates the 4 databases, each with its own user), one Kafka broker in KRaft mode (kafka:9092 inside Docker, localhost:9094 for debugging), prometheus on 9090. Services are not published on host ports except the gateway.

## 2. Conventions

- Java 21, Spring Boot 3.x, Maven. Package root com.ticketflow.<module> (identity, catalog, booking, payment, gateway, common).
- Layers inside each service: web (controllers, DTOs, DTO mappers), application (use cases, transactions), domain (pure Java aggregates, value objects, rules, no Spring or JPA annotations), persistence (JPA entities, Spring Data repositories, entity mappers). Dependencies point from web down to persistence. MapStruct for mappers. Entities never leave the persistence package.
- IDs are UUID. Time is Instant (UTC, ISO-8601). Money is long amountMinor + String currency (default KZT), never floating point; every service has its own Money value object in its domain.
- All REST paths start with /api/v1. Errors are RFC 7807 ProblemDetail produced by one @RestControllerAdvice in common.error, with extra properties code, correlationId and errors (for validation).
- Status codes: 201 + Location on create, 204 on delete, 400 validation, 401 no/invalid token, 403 wrong role or not the owner, 404 not found, 409 business conflict, 423 locked account, 503 dependency unavailable.
- Every request carries X-Correlation-Id. The gateway creates it when missing and returns it in the response.
- Profiles: dev, test, docker. All settings are bound to @ConfigurationProperties classes. Secrets only from environment variables (section 9).

## 3. Security

- JWT HS256, key from JWT_SECRET (at least 32 characters), issuer JWT_ISSUER, access token lifetime JWT_TTL_MINUTES. Claims: sub = user id, email, roles (array of strings). Roles: ATTENDEE (default on register), ORGANISER, ADMIN. Spring authorities are ROLE_<role>.
- Refresh tokens (bonus, owner A): opaque random string, only its SHA-256 hash is stored, lifetime REFRESH_TTL_DAYS, rotated on every use (the old one is revoked), revoked on logout.
- Gateway rejects missing or invalid tokens with 401 before routing and forwards the Authorization header unchanged. Every service validates the token again (OAuth2 Resource Server with a JWT decoder built from common.security).
- Public: POST /api/v1/auth/register, /login, /refresh, /actuator/health/**, Swagger UI and /v3/api-docs. Everything else needs a token.
- Ownership rules: a booking and its payment are visible and cancellable only by their owner (or ADMIN); an organiser edits only shows with ownerId = own user id.
- BCrypt for passwords. CORS allows one origin from CORS_ALLOWED_ORIGIN (gateway).
- Seed users (identity migration V2, passwords only in README, only BCrypt hashes in the migration): admin@ticketflow.test id 00000000-0000-0000-0000-00000000a001 (ADMIN), organiser@ticketflow.test id 00000000-0000-0000-0000-00000000b001 (ORGANISER), attendee@ticketflow.test id 00000000-0000-0000-0000-00000000c001 (ATTENDEE).
- Audit (bonus, owner A): an @Audited annotation plus an aspect in common.security that logs actor, action, target and correlation id for sensitive operations (role change, refund, show delete, booking cancel).

## 4. REST contract (all through the gateway, token required unless Public)

### identity-service (A): User 1..* LoginRecord, User 1..* RefreshToken

| Endpoint | Who | Notes |
| --- | --- | --- |
| POST /api/v1/auth/register | Public | email, password (min 8), displayName. 201 + Location, 409 if email exists |
| POST /api/v1/auth/login | Public | 200 {accessToken, refreshToken, tokenType, expiresInSeconds}, 401 bad credentials, 423 locked |
| POST /api/v1/auth/refresh | Public | body refreshToken; rotates it; 401 if unknown, expired or revoked |
| POST /api/v1/auth/logout | any role | body refreshToken; revokes it; 204 |
| GET /api/v1/users/me | any role | current profile |
| PUT /api/v1/users/me | any role | change displayName |
| GET /api/v1/users/me/logins | any role | paged login history |
| GET /api/v1/users | ADMIN | paged search: email (contains), role, page, size, sort |
| PUT /api/v1/users/{id}/roles | ADMIN | body roles; 409 if it removes the last ADMIN |

Domain rules (unit tested): 5 consecutive failed logins lock the account for 15 minutes; the last ADMIN cannot lose the role; a refresh token can be used once.

### catalog-service (C): Show 1..* Seat

| Endpoint | Who | Notes |
| --- | --- | --- |
| GET /api/v1/shows | any role | paged search: title, city, status, from, to |
| GET /api/v1/shows/{id} | any role | cached (bonus) |
| POST /api/v1/shows | ORGANISER, ADMIN | creates DRAFT, ownerId = token sub |
| PUT /api/v1/shows/{id} | owner ORGANISER or ADMIN | ownership rule; evicts the cache |
| POST /api/v1/shows/{id}/seats | owner or ADMIN | rows, seatsPerRow, priceMinor, currency; generates seats; 409 if seats already exist |
| GET /api/v1/shows/{id}/seats | any role | filter by status |
| POST /api/v1/shows/{id}/publish | owner or ADMIN | 409 if no seats or startsAt is in the past |
| DELETE /api/v1/shows/{id} | owner or ADMIN | 204; 409 if any seat is SOLD |
| GET /api/v1/shows/{id}/quote?seatIds=a,b | any role | used synchronously by booking-service (section 7) |

Quote response: {showId, status, startsAt, currency, totalMinor, seats:[{seatId, label, priceMinor, status}]}; 404 for unknown show or seat. Domain rules (unit tested): a seat moves AVAILABLE to HELD to SOLD, or HELD back to AVAILABLE; a SOLD seat goes back to AVAILABLE only when a BookingCancelled with reason USER_REQUEST releases it, and nothing else; a show cannot be published without seats. Seat has @Version.

### booking-service (B): Booking 1..* BookingItem

| Endpoint | Who | Notes |
| --- | --- | --- |
| POST /api/v1/bookings | ATTENDEE | showId, seatIds (1..6), paymentToken. 201 + Location, status PENDING; 409 if show not PUBLISHED or a seat not AVAILABLE; 503 + Retry-After when the circuit breaker is open |
| GET /api/v1/bookings/{id} | owner or ADMIN | 403 for someone else's booking |
| GET /api/v1/bookings | ATTENDEE own, ADMIN all | paged search: status, showId, from, to |
| POST /api/v1/bookings/{id}/cancel | owner or ADMIN | only CONFIRMED and show not started, otherwise 409; response includes refundEligible (true when the show starts in at least REFUND_WINDOW_HOURS hours) |
| GET /api/v1/bookings/{id}/items | owner or ADMIN | |
| GET /api/v1/bookings/stats | ADMIN | counts per status |

Statuses: PENDING, CONFIRMED, CANCELLED, REJECTED. Allowed transitions (domain rule, unit tested): PENDING to CONFIRMED, PENDING to CANCELLED (payment failed), PENDING to REJECTED (seats unavailable), CONFIRMED to CANCELLED (user). Booking has @Version and stores showStartsAt from the quote.

### payment-service (D): Payment 1..* PaymentAttempt

| Endpoint | Who | Notes |
| --- | --- | --- |
| GET /api/v1/payments/{id} | owner or ADMIN | |
| GET /api/v1/payments/by-booking/{bookingId} | owner or ADMIN | |
| GET /api/v1/payments | own, ADMIN all | paged search: status, from, to |
| GET /api/v1/payments/{id}/attempts | owner or ADMIN | |
| POST /api/v1/payments/{id}/refund | ADMIN | body reason; only SUCCEEDED, otherwise 409 |
| GET /api/v1/payments/stats | ADMIN | totals per status |

Payments are created only by consuming SeatsHeld. Provider chosen by property payments.provider (conditional beans): stub (default) and sandbox. Stub: token tok_ok approves, tok_declined is always declined (CARD_DECLINED), tok_flaky fails twice then approves (retry demo), any other token is declined (UNKNOWN_TOKEN). Sandbox: approves when total is at most 1 000 000 minor units, otherwise INSUFFICIENT_FUNDS. Domain rules (unit tested): refund only SUCCEEDED and only once; at most 3 attempts.

## 5. Business process (choreography over Kafka)

1. POST /bookings: booking-service asks catalog for a quote (sync, circuit breaker), stores Booking PENDING with items and total, publishes BookingCreated (through the outbox, section 6).
2. catalog-service consumes BookingCreated and holds all seats in one transaction (Seat @Version). On success it publishes SeatsHeld. If a seat is not AVAILABLE or an optimistic-lock conflict happens, it publishes SeatsHoldRejected.
3. payment-service consumes SeatsHeld, charges through the provider (up to 3 attempts), stores Payment and attempts, publishes PaymentSucceeded or PaymentFailed.
4. booking-service consumes PaymentSucceeded, sets CONFIRMED and publishes BookingConfirmed; catalog consumes it and marks seats SOLD.

Failure and compensation:

- SeatsHoldRejected: the booking becomes REJECTED.
- PaymentFailed: the booking becomes CANCELLED (reason PAYMENT_FAILED), BookingCancelled is published and catalog releases the seats (compensation). Demo: book with token tok_declined.
- The user (or ADMIN) cancels a CONFIRMED booking before the show starts: the booking becomes CANCELLED (USER_REQUEST) and BookingCancelled is published; catalog releases the seats (SOLD back to AVAILABLE) so they can be sold again. The refund depends on time: if the show starts in at least REFUND_WINDOW_HOURS (default 24) hours, booking-service sets refundEligible = true and payment-service refunds the whole payment (status REFUNDED; no partial refunds, no fees; the refund is only recorded, no money is really moved). If the show starts sooner, the cancel is still accepted and the seats are still released, but refundEligible = false and the payment stays SUCCEEDED (non-refundable). After the show has started the cancel is rejected with 409. PENDING bookings cannot be cancelled by the user (the saga is still running); they end as CONFIRMED, CANCELLED or REJECTED by events.
- PaymentFailed or a rejected payment never needs a refund: BookingCancelled with reason PAYMENT_FAILED always has refundEligible = false.
- Handlers are idempotent: an event for an aggregate already in a terminal state is ignored and logged, and every consumer also records processed messageIds (section 6).

## 6. Kafka

| Topic | Key | Events | Producer | Consumers |
| --- | --- | --- | --- | --- |
| booking.events | bookingId | BookingCreated, BookingConfirmed, BookingCancelled | booking | catalog (all three), payment (BookingCancelled) |
| inventory.events | bookingId | SeatsHeld, SeatsHoldRejected | catalog | payment (SeatsHeld), booking (SeatsHoldRejected) |
| payment.events | bookingId | PaymentSucceeded, PaymentFailed | payment | booking |

Each topic: 3 partitions, replication 1, plus <topic>.DLT. Consumer groups: booking-service, catalog-service, payment-service. Error handling in every consumer: DefaultErrorHandler, fixed back-off 1 s, 3 retries, then DeadLetterPublishingRecoverer to <topic>.DLT; ErrorHandlingDeserializer sends malformed JSON straight to the DLT.

Event classes live in common.event (Java records, JSON with an eventType discriminator). Every event has messageId (UUID), occurredAt (Instant), bookingId (UUID) plus:

| Event | Extra fields |
| --- | --- |
| BookingCreated | userId, showId, seatIds, totalMinor, currency, paymentToken |
| BookingConfirmed | userId, showId, seatIds |
| BookingCancelled | userId, showId, seatIds, reason (USER_REQUEST or PAYMENT_FAILED), refundEligible (boolean) |
| SeatsHeld | userId, showId, seatIds, totalMinor, currency, paymentToken |
| SeatsHoldRejected | showId, seatIds, reason (SEAT_UNAVAILABLE, SHOW_NOT_PUBLISHED, CONFLICT) |
| PaymentSucceeded | paymentId, totalMinor, currency |
| PaymentFailed | paymentId, reason (CARD_DECLINED, UNKNOWN_TOKEN, INSUFFICIENT_FUNDS, PROVIDER_ERROR) |

Bonus (owner B):

- Transactional outbox in booking-service: the booking row and an outbox_events row are written in one transaction; a @Scheduled relay publishes unpublished rows (FOR UPDATE SKIP LOCKED) and marks them published.
- Idempotent consumers: common.kafka provides a helper that inserts (messageId, consumer) into a processed_messages table in the same transaction as the handler and skips duplicates. Every service that consumes events adds its own Flyway migration for that table and uses the helper.

## 7. Synchronous call

booking-service calls catalog-service GET /api/v1/shows/{id}/quote. Spring HTTP interface (@HttpExchange) on RestClient, connect timeout 1 s, read timeout 2 s, forwards the caller's Bearer token and X-Correlation-Id. Resilience4j circuit breaker named catalog: sliding window 5, minimum 3 calls, failure rate 50 percent, open for 10 s. The fallback throws DependencyUnavailableException, which is returned as a 503 ProblemDetail with Retry-After: 10.

## 8. Observability and quality

- Actuator exposes only health, info, prometheus; liveness and readiness probes enabled, readiness includes the database. Actuator is not routed through the gateway.
- Business metrics: users_registered_total (identity), seats_held_total (catalog), bookings_created_total (booking), payments_processed_total with tag result (payment). All metrics carry the tag application.
- Logs: Spring Boot structured JSON logging, MDC key correlationId, propagated through REST calls and Kafka headers.
- Bonus (owner D): an end-to-end test of the business process (success and payment declined) run with Testcontainers against docker-compose.yml, and GitHub Actions CI that builds and tests every pull request.
- Bonus (owner C): caching of show details (Caffeine).

## 9. Environment variables (.env.example, committed with placeholders only)

JWT_SECRET, JWT_ISSUER, JWT_TTL_MINUTES, REFRESH_TTL_DAYS, CORS_ALLOWED_ORIGIN, KAFKA_BOOTSTRAP_SERVERS, IDENTITY_DB_PASSWORD, CATALOG_DB_PASSWORD, BOOKING_DB_PASSWORD, PAYMENT_DB_PASSWORD, PAYMENTS_PROVIDER, CATALOG_SERVICE_URL. Optional with a default: REFUND_WINDOW_HOURS (24).

## 10. Who edits what

common.error: C. common.event and common.kafka: B. common.security (including audit): A. common.logging and common.metrics: D. Pipelines and git hooks (.github/workflows, .githooks): D. gateway/src/test/.../e2e: D. Others ask the owner in a PR comment.

## 11. Definition of done for every PR

mvn verify is green; Flyway migration for every schema change; OpenAPI annotations on new endpoints; no secrets; at least one approval from another member; reused SIS code is marked in the commit message; the author can explain every line.
