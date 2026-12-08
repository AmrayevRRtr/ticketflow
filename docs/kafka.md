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

- **Rules.** Make handlers idempotent (an event may arrive twice); throw to trigger a retry, do not catch and swallow. Watch a topic: `docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic booking.events --from-beginning --property print.key=true --property print.headers=true`.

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
