# TicketFlow architecture

TicketFlow is an event ticketing system. Car sharing is the fallback domain if another team in the lab group has already chosen event ticketing.

## Bounded contexts

| Context | Owner | Responsibility | Aggregates |
| --- | --- | --- | --- |
| Identity | Rakhmatulin Dilshat | Users, roles, JWT and refresh tokens. The only token issuer. | User, LoginRecord, RefreshToken |
| Catalog | Azimbay Zhanel | Shows and seat maps. Source of truth for prices and seat availability. | Show, Seat |
| Booking | Bashar Darya | The core business process of booking seats for a show. | Booking, BookingItem |
| Payment | Amrayev Ruslan | Simulated payments, attempts and refunds. | Payment, PaymentAttempt |

Clients call the Spring Cloud Gateway, which checks the JWT and routes requests. Each service owns its PostgreSQL database. Booking requests a price and availability quote from Catalog over REST. Booking, Catalog and Payment communicate state changes through Kafka.

## Kafka events

| Topic | Key | Event types | Producer | Consumers |
| --- | --- | --- | --- | --- |
| `booking.events` | `bookingId` | BookingCreated, BookingConfirmed, BookingCancelled | Booking | Catalog, Payment |
| `inventory.events` | `bookingId` | SeatsHeld, SeatsHoldRejected | Catalog | Payment, Booking |
| `payment.events` | `bookingId` | PaymentSucceeded, PaymentFailed | Payment | Booking |

Each topic has a corresponding `.DLT` topic. Consumers retry processing three times before sending a failed record to the dead-letter topic. The [service contract](contract.md) defines which event types each consumer handles.

On the success path, Booking creates the booking, Catalog holds the seats, Payment charges the customer, Booking confirms the booking, and Catalog marks the seats as sold. If Payment declines the charge, Booking cancels the booking and Catalog releases the seats. Use `tok_declined` to demonstrate this path. Booking rejects requests when the seats are unavailable.

## Synchronous calls

Booking calls Catalog at `GET /api/v1/shows/{id}/quote?seatIds=...` through a declarative HTTP interface on RestClient. The connect timeout is one second and the read timeout is two seconds. A Resilience4j circuit breaker returns HTTP 503 with a `Retry-After` header when the fallback is triggered.

## Planned bonus items

Transactional outbox and idempotent consumers, refresh tokens, an audit aspect, GitHub Actions CI, an end-to-end test of the booking flow, and caching of show details.

## Platform

Maven builds a shared `common` library, the reactive `gateway`, and the four Spring Boot services. The services use the servlet-only error advice from `common`. The gateway sets and forwards `X-Correlation-Id`, and it collects each service's OpenAPI document for Swagger UI.

Compose starts PostgreSQL and Kafka before the business services. Their readiness probes include their own database connection. The gateway waits for the four services, and Prometheus scrapes the gateway, the four services, and its own metrics endpoint.
