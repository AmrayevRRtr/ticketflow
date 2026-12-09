# ADR 0003: Choreography over Kafka with compensation

## Context

A booking spans three services with their own databases: catalog-service holds the seats, payment-service charges the card and booking-service owns the booking status. One ACID transaction across them is impossible (database per service). The flow must survive a slow or stopped service, and a failed payment must undo the seat hold.

## Decision

The booking is a **choreography saga** over Kafka (contract section 5):

- each service consumes the events it cares about, changes only its own data in a local transaction and publishes the next event: BookingCreated, then SeatsHeld or SeatsHoldRejected, then PaymentSucceeded or PaymentFailed, then BookingConfirmed or BookingCancelled;
- failures are undone by **compensation**, not by rollback: PaymentFailed makes booking publish BookingCancelled (PAYMENT_FAILED), and catalog releases the HELD seats. A user cancel publishes BookingCancelled (USER_REQUEST); catalog releases the SOLD seats and payment refunds when `refundEligible` is true;
- the key of every event is bookingId, so the events of one booking stay in order on one partition;
- reliability comes from the transactional outbox (ADR-0004), idempotent consumers (`processed_messages`), retries and dead-letter topics.

The only synchronous call is booking's quote request to catalog at creation, behind a circuit breaker. It gives the user an immediate 409 for a sold seat or an unpublished show.

## Alternatives considered

- **Orchestration** (a saga orchestrator in booking-service that sends commands and waits for replies): the flow is visible in one class, and timeouts are easy to add. But it needs command topics and a persisted saga state machine, and it couples the orchestrator to every step. With four steps and one compensation, choreography is simpler, and each team owns its own consumer.
- **Two-phase commit (XA) across the three databases and Kafka**: gives atomic behaviour, but blocks all participants while one is slow and needs an XA transaction manager. Kafka does not take part in XA, and it is not in the course stack.
- **Synchronous REST calls** (booking calls catalog hold, then payment charge): easy to read, but the services are tied together in time. One stopped service fails the whole booking, retries can charge twice, and an undo after a timeout is unclear.

## Consequences

- Services are loosely coupled: catalog or payment can be down for a while, and the saga continues when they return.
- The booking is **eventually consistent**: POST returns 201 PENDING and the client polls for CONFIRMED, CANCELLED or REJECTED.
- The whole flow is not in one place. docs/flow.md has the sequence diagrams, and the correlation id in the logs and Kafka headers follows one booking across services.
- Every consumer must be idempotent and must tolerate events that arrive late; booking only moves a PENDING booking.
- There is no timeout for a booking stuck in PENDING; an expiry job would be the next step.
