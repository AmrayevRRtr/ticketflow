-- Idempotent consumers (common.kafka.IdempotentHandler): one row per Kafka message payment-service has handled.
create table processed_messages (
    message_id   uuid        not null,
    consumer     varchar(64) not null,
    processed_at timestamptz not null default now(),
    primary key (message_id, consumer)
);
