-- Transactional outbox (ADR-0004): an event is written here in the same transaction as the booking
-- change; OutboxRelay sends it to Kafka and sets published_at.
create table outbox_events (
    id           uuid         primary key,  -- the event's messageId
    topic        varchar(100) not null,
    message_key  varchar(100) not null,     -- the Kafka key (bookingId)
    payload      jsonb        not null,
    correlation_id varchar(100),            -- X-Correlation-Id of the request that caused the event
    created_at   timestamptz  not null,
    published_at timestamptz
);

-- The relay only reads unpublished rows, oldest first.
create index ix_outbox_events_unpublished on outbox_events (created_at) where published_at is null;
