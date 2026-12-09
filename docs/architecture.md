# TicketFlow architecture

TicketFlow handles event ticketing through four bounded contexts. Each service owns its data and makes changes through its own application layer.

## Bounded context map

| Context | Owner | Responsibility | Aggregates |
| --- | --- | --- | --- |
| Identity | Rakhmatulin Dilshat | Users, roles, JWT access tokens and refresh tokens. | User, LoginRecord, RefreshToken |
| Catalog | Azimbay Zhanel | Shows, seat maps, ticket prices and seat availability. | Show, Seat |
| Booking | Bashar Darya | Reservations, their status and refund eligibility. | Booking, BookingItem |
| Payment | Amrayev Ruslan | Simulated charges, attempts and refund records. | Payment, PaymentAttempt |

```mermaid
flowchart LR
    Identity["Identity<br/>Users, roles and tokens"]
    Catalog["Catalog<br/>Shows and seats"]
    Booking["Booking<br/>Reservations"]
    Payment["Payment<br/>Charges and refunds"]

    Identity -.->|JWT claims| Catalog
    Identity -.->|JWT claims| Booking
    Identity -.->|JWT claims| Payment
    Booking -->|REST quote| Catalog
    Booking -->|Created, confirmed and cancelled| Catalog
    Booking -->|Cancelled with refund eligibility| Payment
    Catalog -->|Hold rejected| Booking
    Catalog -->|Seats held| Payment
    Payment -->|Charge succeeded or failed| Booking
```

The solid arrows show REST calls or Kafka event flow. The dotted arrows show where services validate the token claims that Identity issues.

## Component diagram

```mermaid
flowchart TB
    Client["API client or Swagger UI"]

    subgraph Stack["Docker Compose network"]
        Gateway["Reactive API gateway"]
        Identity["identity-service"]
        Catalog["catalog-service"]
        Booking["booking-service"]
        Payment["payment-service"]
        Kafka["Kafka broker"]
        Prometheus["Prometheus"]

        subgraph Databases["PostgreSQL"]
            IdentityDb[("identity_db")]
            CatalogDb[("catalog_db")]
            BookingDb[("booking_db")]
            PaymentDb[("payment_db")]
        end

        Gateway --> Identity
        Gateway --> Catalog
        Gateway --> Booking
        Gateway --> Payment
        Identity --> IdentityDb
        Catalog --> CatalogDb
        Booking --> BookingDb
        Payment --> PaymentDb
        Booking -->|REST quote| Catalog
        Booking --- Kafka
        Catalog --- Kafka
        Payment --- Kafka
        Prometheus -.-> Gateway
        Prometheus -.-> Identity
        Prometheus -.-> Catalog
        Prometheus -.-> Booking
        Prometheus -.-> Payment
    end

    Client -->|HTTP with Bearer JWT| Gateway
```

Maven builds `common`, `gateway` and the four business services. The servlet services share `ProblemDetail` handling and validate JWTs using the shared security configuration. The gateway validates protected requests, forwards `Authorization` and `X-Correlation-Id`, and aggregates the four OpenAPI specifications.

Compose starts PostgreSQL and Kafka before the business services. The services' readiness probes include their database connections, and the gateway waits for all four services. Prometheus scrapes the gateway, the business services and its own metrics endpoint.

## Booking, payment and compensation

1. Booking requests a Catalog quote with the caller's Bearer token and correlation ID. It writes the PENDING booking and `BookingCreated` outbox row in one database transaction.
2. Catalog holds all requested seats in a transaction and publishes `SeatsHeld` or `SeatsHoldRejected`. A rejection takes the booking to REJECTED.
3. Payment charges the amount carried by `SeatsHeld`. On success, Booking becomes CONFIRMED and publishes `BookingConfirmed`, which makes Catalog mark the held seats SOLD.
4. On a declined payment, Booking becomes CANCELLED with reason `PAYMENT_FAILED` and sends `BookingCancelled` with `refundEligible: false`. Catalog releases the HELD seats.

The owner or an admin can cancel a confirmed booking before the show starts. Catalog releases the SOLD seats on `BookingCancelled` with reason `USER_REQUEST`, regardless of refund eligibility. Booking sets `refundEligible` when the show is at least `REFUND_WINDOW_HOURS` away, including the exact threshold. The default is 24 hours. An eligible cancellation records a full, simulated refund and the payment becomes REFUNDED. A cancellation closer to the show leaves the payment SUCCEEDED. Booking returns 409 for a PENDING booking or once the show starts. See the [sequence diagrams](flow.md) and [service contract](contract.md).

## Synchronous quotes and Kafka delivery

Booking calls `GET /api/v1/shows/{id}/quote?seatIds=...` using a declarative HTTP interface on RestClient. It uses a one-second connect timeout, a two-second read timeout and a Resilience4j circuit breaker with a 503 response and `Retry-After` when the dependency is unavailable.

| Topic | Producer | Consumers and events |
| --- | --- | --- |
| `booking.events` | Booking | Catalog receives `BookingCreated`, `BookingConfirmed` and `BookingCancelled`. Payment receives `BookingCancelled`. |
| `inventory.events` | Catalog | Payment receives `SeatsHeld`. Booking receives `SeatsHoldRejected`. |
| `payment.events` | Payment | Booking receives `PaymentSucceeded` and `PaymentFailed`. |

`bookingId` is the Kafka key, which preserves the order of a booking's records within a topic partition. The outbox relay publishes Booking's stored events after commit. Consumers use their local `processed_messages` table and domain state checks to handle repeated delivery. Consumer failures are retried three times at one-second intervals. Records that exhaust retries and records with malformed JSON go to the topic's `.DLT`. [Kafka guide](kafka.md)

Catalog caches show details by show ID in Caffeine. The default TTL is five minutes and the maximum size is 1,000 entries. Set `ticketflow.catalog.show-cache.ttl` and `ticketflow.catalog.show-cache.maximum-size` to tune these limits. Updating, publishing or deleting a show evicts its cached entry. Seat lists and quotes query current seat state.

## Glossary

| Term | Meaning |
| --- | --- |
| Show | A scheduled event with a start time, organiser and seat map. |
| Seat | One priced place in a show's seat map, with status AVAILABLE, HELD or SOLD. |
| Hold | A temporary reservation of a seat for a booking while payment is pending. |
| Quote | Catalog's snapshot of selected seats, their statuses and the total in minor currency units. |
| Booking | An attendee's reservation of selected seats for one show. |
| Payment | The simulated charge for a booking, with attempts and an optional refund record. |
| Organiser | A user with the ORGANISER role who manages their own shows. |
| Attendee | A user with the ATTENDEE role who can book seats. |
| Compensation | A follow-up action that releases seats after a failed payment or cancellation and records a refund when eligible. |
