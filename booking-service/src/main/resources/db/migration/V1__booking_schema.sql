create table bookings (
    id             uuid primary key,
    user_id        uuid         not null,
    show_id        uuid         not null,
    show_starts_at timestamptz  not null,
    status         varchar(16)  not null,
    cancel_reason  varchar(32),
    total_minor    bigint       not null,
    currency       varchar(3)   not null,
    created_at     timestamptz  not null,
    updated_at     timestamptz  not null,
    version        bigint       not null,
    constraint ck_bookings_total check (total_minor >= 0),
    constraint ck_bookings_status check (status in ('PENDING', 'CONFIRMED', 'CANCELLED', 'REJECTED')),
    constraint ck_bookings_cancel_reason check (cancel_reason in ('USER_REQUEST', 'PAYMENT_FAILED'))
);

-- The list endpoint filters by owner, status and show and sorts by creation time.
create index ix_bookings_user_created on bookings (user_id, created_at);
create index ix_bookings_status_created on bookings (status, created_at);
create index ix_bookings_show on bookings (show_id);

create table booking_items (
    id          uuid primary key,
    booking_id  uuid         not null references bookings (id) on delete cascade,
    seat_id     uuid         not null,
    label       varchar(32),
    price_minor bigint       not null,
    currency    varchar(3)   not null,
    constraint uq_booking_items_seat unique (booking_id, seat_id),
    constraint ck_booking_items_price check (price_minor >= 0)
);

create index ix_booking_items_booking on booking_items (booking_id);
