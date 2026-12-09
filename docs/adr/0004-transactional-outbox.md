# ADR 0004: Transactional outbox in booking-service

## Context

Booking-service changes a booking in PostgreSQL and must tell the other services through Kafka (BookingCreated, BookingConfirmed, BookingCancelled). A database transaction and a Kafka send cannot be one atomic operation. Earlier, the event was sent after the commit (`@TransactionalEventListener(AFTER_COMMIT)`). If the service crashed or Kafka was down between the commit and the send, the booking stayed PENDING for ever: catalog never held the seats and payment never charged.

## Decision

The event is written to the `outbox_events` table in the same transaction as the booking change (`OutboxStore.add`). The table stores the event id (messageId), topic, message key (bookingId), JSON payload, correlation id, `created_at` and `published_at`.

`OutboxRelay` is a `@Scheduled` job (every `booking.outbox.relay-interval`, default 500 ms):

- in one transaction it selects the oldest unpublished rows with `FOR UPDATE SKIP LOCKED` (at most `batch-size`, default 100);
- it sends each row through `EventPublisher` and waits for the broker's acknowledgement;
- it sets `published_at` on the rows that were sent.

The run stops at the first failed send, so events of one booking keep their order. Producer timeouts (`max.block.ms` 5 s, `delivery.timeout.ms` 10 s) bound how long a run waits when Kafka is down.

## Alternatives considered

- **Send after commit** (the previous solution): simple, but loses events on a crash or a Kafka outage.
- **Send inside the transaction**: an event could go out for a booking that later rolls back.
- **Kafka transactions together with the database (chained transaction managers)**: not atomic either (two commits), and more complex.
- **Change data capture (Debezium)**: reads the outbox from the PostgreSQL WAL without polling, but adds a Kafka Connect cluster and a library outside the course stack.
- **Circuit breaker on the Kafka send**: fails fast, but still loses the event. The circuit breaker is used for the synchronous catalog call instead (contract section 7).

## Consequences

- A booking change and its event are committed together, or neither is.
- When Kafka is down, bookings are still accepted (201); the events wait in the table and go out when Kafka returns (proved by `OutboxRelayIT`).
- Delivery is **at least once**: if the service crashes after the send but before `published_at` is committed, the row is sent again. Consumers must be idempotent; they use `processed_messages` through `IdempotentHandler` and status checks.
- Events reach Kafka up to one relay interval later (about 0.5 s).
- The relay keeps the row locks while it waits for Kafka. `SKIP LOCKED` lets a second instance take other rows instead of waiting. With several instances, two events of one booking could be sent by different instances out of order; booking-service runs as one instance in this project.
- Published rows are not deleted yet. A cleanup job (for example, delete rows published more than 7 days ago) is future work.
