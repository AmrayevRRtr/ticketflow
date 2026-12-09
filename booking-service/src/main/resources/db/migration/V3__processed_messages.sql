-- Idempotent consumers: one row per Kafka message this service has handled (see docs/kafka.md).
create table processed_messages (
    message_id   uuid        not null,
    consumer     varchar(64) not null,
    processed_at timestamptz not null default now(),
    primary key (message_id, consumer)
);
