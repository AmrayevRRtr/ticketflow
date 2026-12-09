# Booking flow (saga)

TicketFlow books seats with a **choreography saga** over Kafka (ADR-0003): no central coordinator. Each service reacts to events, changes only its own database and publishes the next event. Key = bookingId on every topic, so all events of one booking stay in one partition, in order.

Building blocks in every step:

- **Outbox** (booking-service, ADR-0004): the booking change and its event are committed together. `OutboxRelay` sends the event within about 0.5 s.
- **Idempotent consumers**: `processed_messages` + `IdempotentHandler` skip a redelivered message. Booking also only moves a PENDING booking.
- **Retries and DLT**: a listener that throws is retried 3 times (1 s apart). The record then goes to `<topic>.DLT` (docs/kafka.md).

## 1. Success path

```mermaid
sequenceDiagram
    autonumber
    actor U as Attendee
    participant G as gateway
    participant B as booking-service
    participant C as catalog-service
    participant P as payment-service
    participant K as Kafka

    U->>G: POST /api/v1/bookings {showId, seatIds, paymentToken}
    G->>B: forward (JWT)
    B->>C: GET /shows/{id}/quote (circuit breaker "catalog")
    C-->>B: PUBLISHED, seats AVAILABLE, prices
    B->>B: tx: booking PENDING + outbox BookingCreated
    B-->>U: 201 PENDING, Location
    B->>K: OutboxRelay: BookingCreated (booking.events)
    K->>C: BookingCreated
    C->>C: tx: seats AVAILABLE -> HELD (@Version)
    C->>K: SeatsHeld (inventory.events)
    K->>P: SeatsHeld
    P->>P: charge (up to 3 attempts), Payment SUCCEEDED
    P->>K: PaymentSucceeded (payment.events)
    K->>B: PaymentSucceeded
    B->>B: tx: processed_messages + PENDING -> CONFIRMED + outbox BookingConfirmed
    B->>K: OutboxRelay: BookingConfirmed
    K->>C: BookingConfirmed
    C->>C: seats HELD -> SOLD
    U->>G: GET /api/v1/bookings/{id}
    G->>B: forward
    B-->>U: 200 CONFIRMED
```

## 2. Payment failure (compensation)

Demo: book with `paymentToken = tok_declined`.

```mermaid
sequenceDiagram
    autonumber
    participant B as booking-service
    participant C as catalog-service
    participant P as payment-service
    participant K as Kafka

    Note over B,C: steps 1-11 as in the success path: booking PENDING, seats HELD
    K->>P: SeatsHeld
    P->>P: provider declines (CARD_DECLINED), Payment FAILED
    P->>K: PaymentFailed
    K->>B: PaymentFailed
    B->>B: tx: PENDING -> CANCELLED (PAYMENT_FAILED) + outbox BookingCancelled(refundEligible=false)
    B->>K: OutboxRelay: BookingCancelled
    K->>C: BookingCancelled
    C->>C: compensation: seats HELD -> AVAILABLE
    K->>P: BookingCancelled (refundEligible=false)
    P->>P: nothing to refund
```

If catalog cannot hold the seats (taken, show not published, optimistic-lock conflict), it publishes `SeatsHoldRejected` instead of `SeatsHeld`. Booking then sets REJECTED. Nothing was held or charged, so no compensation event is needed.

## 3. User cancel with refund

The owner (or ADMIN) cancels a CONFIRMED booking before the show starts. Booking decides the refund: `refundEligible = true` when the show starts in at least `REFUND_WINDOW_HOURS` (default 24) hours.

```mermaid
sequenceDiagram
    autonumber
    actor U as Owner
    participant B as booking-service
    participant C as catalog-service
    participant P as payment-service
    participant K as Kafka

    U->>B: POST /api/v1/bookings/{id}/cancel (through the gateway)
    alt booking not CONFIRMED or show already started
        B-->>U: 409 ProblemDetail
    else CONFIRMED and show in the future
        B->>B: tx: CONFIRMED -> CANCELLED (USER_REQUEST), refundEligible = startsAt >= now + window, outbox BookingCancelled
        B-->>U: 200 CANCELLED, refundEligible
        B->>K: OutboxRelay: BookingCancelled
        K->>C: BookingCancelled
        C->>C: seats SOLD -> AVAILABLE (sellable again)
        K->>P: BookingCancelled
        alt refundEligible = true
            P->>P: Payment SUCCEEDED -> REFUNDED (whole amount, recorded only)
        else refundEligible = false
            P->>P: Payment stays SUCCEEDED (non-refundable)
        end
    end
```

## Booking statuses

```mermaid
stateDiagram-v2
    [*] --> PENDING: POST /bookings
    PENDING --> CONFIRMED: PaymentSucceeded
    PENDING --> CANCELLED: PaymentFailed (PAYMENT_FAILED)
    PENDING --> REJECTED: SeatsHoldRejected
    CONFIRMED --> CANCELLED: user cancel (USER_REQUEST)
    CANCELLED --> [*]
    REJECTED --> [*]
```

## Limitations

- **Eventual consistency**: POST returns PENDING; the final status arrives through events, usually within a second. Clients poll `GET /bookings/{id}`.
- **A booking can stay PENDING** if a downstream service is down for a long time. Events wait in Kafka (or in the outbox), so the saga resumes when the service returns. There is no timeout that expires old PENDING bookings yet.
- **At-least-once delivery**: duplicates are expected and skipped by idempotent consumers.
- **Poison messages** end in a DLT. Nobody replays them automatically; replay is a manual operation.
- **Catalog is called synchronously** only for the quote at creation. When it is down, the circuit breaker answers 503 with `Retry-After` at once instead of waiting for timeouts.
