create table processed_messages (
    message_id        uuid        not null,
    consumer          varchar(64) not null,
    processed_at      timestamptz not null default now(),
    -- The inventory reply is pending until the broker acknowledges publication.
    hold_outcome      varchar(32),
    hold_occurred_at  timestamptz,
    hold_published_at timestamptz,
    primary key (message_id, consumer),
    constraint ck_hold_reply check (
        (hold_outcome is null and hold_occurred_at is null and hold_published_at is null)
        or (hold_outcome is not null and hold_occurred_at is not null)
    )
);
