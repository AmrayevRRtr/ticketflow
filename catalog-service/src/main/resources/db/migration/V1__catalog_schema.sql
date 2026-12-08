create table shows (
    id        uuid         primary key,
    owner_id  uuid         not null,
    title     varchar(200) not null,
    city      varchar(100) not null,
    starts_at timestamptz  not null,
    status    varchar(16)  not null,
    constraint ck_shows_status check (status in ('DRAFT', 'PUBLISHED', 'CANCELLED'))
);

create index ix_shows_starts_at on shows (starts_at, id);
create index ix_shows_status_starts_at on shows (status, starts_at);

create table seats (
    id          uuid        primary key,
    show_id     uuid        not null references shows (id) on delete cascade,
    row_number  int         not null,
    seat_number int         not null,
    price_minor bigint      not null,
    currency    varchar(3)  not null,
    status      varchar(16) not null,
    booking_id  uuid,
    version     bigint      not null default 0,
    constraint uq_seats_position unique (show_id, row_number, seat_number),
    constraint ck_seats_row_number check (row_number between 1 and 50),
    constraint ck_seats_seat_number check (seat_number between 1 and 50),
    constraint ck_seats_price check (price_minor > 0),
    constraint ck_seats_currency check (currency ~ '^[A-Z]{3}$'),
    constraint ck_seats_status check (status in ('AVAILABLE', 'HELD', 'SOLD')),
    constraint ck_seats_booking check ((status = 'AVAILABLE') = (booking_id is null))
);

create index ix_seats_show_status_position on seats (show_id, status, row_number, seat_number);
