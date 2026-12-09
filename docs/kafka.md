# Kafka

- **Setup is automatic.** `common.kafka.KafkaEventsAutoConfiguration` is active in every service with `spring-kafka`: JSON values (`eventType` discriminator, no type headers), `ErrorHandlingDeserializer`, key = `bookingId`, the 3 topics + 3 DLTs (3 partitions, replication 1), `auto.offset.reset=earliest`. Only set `spring.kafka.bootstrap-servers`.
- **Topics and events.** Names in `common.event.Topics`; events are the records in `common.event` (contract section 6). Never send raw strings or maps.
- **Errors.** A listener that throws is retried 3 times, 1 s apart, then the record goes to `<topic>.DLT` (same partition). Malformed JSON goes straight to the DLT. Tune with `ticketflow.kafka.retry-interval` / `ticketflow.kafka.retries` only for tests.
- **Correlation id.** `EventPublisher` copies `X-Correlation-Id` into a header; the listener sees it in the MDC, so logs of one request match across services.
- **Publish** (inject `EventPublisher`; call it after your transaction commits):

```java
eventPublisher.publish(new SeatsHeld(UUID.randomUUID(), Instant.now(), bookingId, userId, showId,
        seatIds, totalMinor, currency, paymentToken));   // topic inventory.events, key bookingId
```

- **Outbox (booking-service).** Booking does not call `EventPublisher` from its use cases: it writes the event to `outbox_events` in the booking transaction, and `OutboxRelay` sends it within about 0.5 s, also after a Kafka outage (ADR-0004). Delivery is at least once, so consume idempotently (below).
- **Consume** (one listener per topic, take the topic interface, switch on the record type; ignore events you do not handle):

```java
@KafkaListener(topics = Topics.BOOKING_EVENTS, groupId = "catalog-service")
void on(BookingEvent event) {
    switch (event) {
        case BookingCreated created -> seatService.hold(created);
        case BookingConfirmed confirmed -> seatService.sell(confirmed);
        case BookingCancelled cancelled -> seatService.release(cancelled);
    }
}
```

- **Rules.** Make handlers idempotent (an event may arrive twice, see below); throw to trigger a retry, do not catch and swallow. Watch a topic: `docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic booking.events --from-beginning --property print.key=true --property print.headers=true`.

## Idempotent consumers

Kafka delivers at least once: after a rebalance or a crash before the offset commit, a listener sees the same message again. `common.kafka.IdempotentHandler` (registered automatically in every service with a `JdbcTemplate`) runs a handler at most once per `(messageId, consumer)`:

1. Add the table to your own Flyway migrations (each service has its own copy, booking-service uses `V3__processed_messages.sql`):

```sql
create table processed_messages (
    message_id   uuid        not null,
    consumer     varchar(64) not null,
    processed_at timestamptz not null default now(),
    primary key (message_id, consumer)
);
```

2. Call it from a `@Transactional` application method (it refuses to run without a transaction), with your consumer group as the consumer name:

```java
@Transactional
public void sell(BookingConfirmed event) {
    idempotency.runOnce(event.messageId(), "catalog-service", () -> markSold(event));
}
```

- The row is inserted with `on conflict do nothing` in the same transaction as your change. A duplicate inserts 0 rows and the handler is skipped; a handler that throws rolls the row back too, so the retry and the DLT work as before.
- Keep your status checks as a second line of defence: two different messages can still describe the same fact.

## Dead-letter demo

booking-service consumes `payment.events`. Send it one malformed record (key `demo-malformed`, broken JSON):

```bash
echo 'demo-malformed:{"eventType":"PaymentSucceeded", broken' | docker compose exec -T kafka \
  /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 --topic payment.events \
  --property parse.key=true --property key.separator=:
```

`ErrorHandlingDeserializer` cannot read it, so it is not retried and goes straight to `payment.events.DLT`, unchanged, with the reason in headers (`kafka_dlt-exception-fqcn` = `DeserializationException`, `kafka_dlt-original-topic`, offset and partition):

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
  --topic payment.events.DLT --from-beginning --property print.key=true --property print.headers=true
```

A well-formed event whose handler keeps failing (for example `PaymentSucceeded` for an unknown bookingId) is tried 4 times (first attempt + 3 retries, 1 s apart) and then lands in the same DLT. Both cases are proved by `BookingSagaIT`. The rest of the partition keeps flowing: one bad record never blocks the saga.
